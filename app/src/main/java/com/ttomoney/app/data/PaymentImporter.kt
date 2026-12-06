package com.ttomoney.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.withTransaction
import com.ttomoney.imports.ParsedPayment
import com.ttomoney.imports.PaymentTextParser
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow

enum class ImportState { REVIEW, RECORDED, LINKED, EXCLUDED }

@Entity(
    tableName = "import_candidates",
    indices = [Index("approvalKey"), Index("entryId"), Index(value = ["date", "amount", "createdAt"])],
)
data class ImportCandidate(
    @PrimaryKey val id: String,
    val source: String,
    val amount: Long?,
    val date: String?,
    val merchant: String?,
    val state: ImportState,
    val reason: String?,
    val entryId: String? = null,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val approvalKey: String? = null,
    val transactionMinute: Int? = null,
    val channel: String? = null,
)

@Dao
interface ImportDao {
    @Query("SELECT * FROM import_candidates WHERE state = 'REVIEW' ORDER BY createdAt DESC, id")
    fun observePending(): Flow<List<ImportCandidate>>

    @Query("SELECT * FROM import_candidates WHERE state = 'EXCLUDED' ORDER BY updatedAt DESC, id")
    fun observeExcluded(): Flow<List<ImportCandidate>>

    @Query("SELECT * FROM import_candidates WHERE id = :id")
    suspend fun find(id: String): ImportCandidate?

    @Query("SELECT merchant FROM import_candidates WHERE entryId = :entryId AND state = 'RECORDED' LIMIT 1")
    suspend fun recordedMerchant(entryId: String): String?

    @Query("""SELECT e.id FROM import_candidates c JOIN entries e ON e.id = c.entryId
        WHERE c.approvalKey = :key AND c.state IN ('RECORDED', 'LINKED')
            AND e.kind = 'EXPENSE' AND e.date = :day AND e.amount = :amount
        GROUP BY e.id LIMIT 2""")
    suspend fun recordedApprovals(key: String, day: Long, amount: Long): List<String>

    @Query("""SELECT EXISTS(SELECT 1 FROM import_candidates WHERE entryId = :entryId
        AND state IN ('RECORDED', 'LINKED') AND approvalKey IS NOT NULL AND approvalKey != :key)""")
    suspend fun hasConflictingApproval(entryId: String, key: String): Boolean

    @Query("""SELECT c.* FROM import_candidates c JOIN entries e ON c.entryId = e.id
        WHERE c.date = :date AND c.amount = :amount AND c.createdAt BETWEEN :from AND :to
            AND c.state = 'RECORDED' AND c.source != 'clipboard'
            AND e.kind = 'EXPENSE' AND e.date = :epochDay AND e.amount = :amount""")
    suspend fun recentRecorded(date: String, epochDay: Long, amount: Long, from: Long, to: Long): List<ImportCandidate>

    @Query("""SELECT * FROM import_candidates WHERE date = :date AND amount = :amount AND state = 'REVIEW'
        AND updatedAt = createdAt AND source != 'clipboard'
        AND (createdAt BETWEEN :from AND :to OR approvalKey = :key)""")
    suspend fun pendingMatches(date: String, amount: Long, from: Long, to: Long, key: String?): List<ImportCandidate>

    @Query("""SELECT EXISTS(SELECT 1 FROM import_candidates WHERE entryId = :entryId
        AND state IN ('RECORDED', 'LINKED') AND source = :source AND channel IS :channel)""")
    suspend fun hasNotificationFrom(entryId: String, source: String, channel: String?): Boolean


    @Insert suspend fun insert(candidate: ImportCandidate)
    @Update suspend fun update(candidate: ImportCandidate)
    @Upsert suspend fun save(candidate: ImportCandidate)
}

sealed interface ImportConfirmation {
    data object Saved : ImportConfirmation
    data object AlreadyProcessed : ImportConfirmation
    data class Compare(val entries: List<LedgerEntry>) : ImportConfirmation
}

class PaymentImporter(private val database: LedgerDatabase) {
    private val ledger = database.ledgerDao()
    private val imports = database.importDao()

    fun observePending() = imports.observePending()
    fun observeExcluded() = imports.observeExcluded()
    suspend fun recordedMerchant(entryId: String) = imports.recordedMerchant(entryId)

    suspend fun receive(
        source: String,
        deliveryKey: String,
        receivedAt: Long,
        text: String,
        excludedKeywords: Set<String>,
        requireReview: Boolean = false,
        excludedMerchants: Set<String> = emptySet(),
        channel: String? = null,
    ): ImportCandidate? {
        val receivedDate = Instant.ofEpochMilli(receivedAt).atZone(SEOUL).toLocalDate()
        val parsed = PaymentTextParser.parse(text, receivedDate.toString()) ?: return null
        val date = parseDate(parsed.date)
        val key = approvalKey(parsed, date)
        val id = fingerprint(source, deliveryKey, text)
        val merchant = parsed.merchant?.let(::merchantKey)
        val merchantExcluded = merchant != null && excludedMerchants.any { merchantKey(it) == merchant }
        val keywordExcluded = excludedKeywords.any { it.isNotBlank() && text.contains(it, ignoreCase = true) }
        val excluded = merchantExcluded || keywordExcluded
        return database.withTransaction {
            imports.find(id)?.let { return@withTransaction it }
            val candidate = ImportCandidate(
                id = id, source = source, amount = parsed.amount, date = date?.toString(), merchant = parsed.merchant,
                state = ImportState.REVIEW, reason = null, createdAt = receivedAt, approvalKey = key,
                transactionMinute = parsed.transactionMinute.takeIf { parsed.eligibleForAutomaticEntry },
                channel = channel,
            )
            val matches = if (!excluded && parsed.eligibleForAutomaticEntry && date != null && parsed.amount != null) {
                matchingNotifications(candidate, date, parsed.amount)
            } else NotificationMatch()
            val matched = matches.entryId
            val possibleDuplicate = matched == null && date != null && parsed.amount != null &&
                database.ledgerStorage().hasMatchingExpense(date.toEpochDay(), parsed.amount)
            val reason = when {
                merchantExcluded -> "제외한 가맹점이에요."
                keywordExcluded -> "제외 키워드에 해당해요."
                matched != null -> "같은 승인 내역에 연결했어요."
                !parsed.eligibleForAutomaticEntry -> "승인·취소·환불 여부를 확인해 주세요."
                parsed.amount == null || date == null || parsed.merchant == null -> "금액·거래일·가맹점을 확인해 주세요."
                possibleDuplicate -> matches.score?.let { "같은 결제인지 확인해 주세요. 일치 점수 $it/100" }
                    ?: "같은 결제가 이미 기록됐는지 확인해 주세요."
                requireReview -> "발신자와 거래 내용을 확인해 주세요."
                else -> null
            }
            val entry = if (reason == null && date != null && parsed.amount != null) {
                val recordedMerchant = requireNotNull(parsed.merchant)
                LedgerEntry(
                    kind = EntryKind.EXPENSE, amount = parsed.amount, date = date,
                    category = ledger.categoryForMerchant(recordedMerchant) ?: "미분류",
                    title = recordedMerchant, createdAt = receivedAt, automatic = true,
                ).also { ledger.save(it) }
            } else null
            val result = candidate.copy(
                state = when {
                    excluded -> ImportState.EXCLUDED
                    matched != null -> ImportState.LINKED
                    entry != null -> ImportState.RECORDED
                    else -> ImportState.REVIEW
                },
                reason = reason,
                entryId = entry?.id ?: matched,
            )
            imports.insert(result)
            if (entry != null) reconcilePending(result, entry.date, entry.amount)
            result
        }
    }

    private suspend fun matchingNotifications(candidate: ImportCandidate, date: LocalDate, amount: Long): NotificationMatch {
        val day = date.toEpochDay()
        val approvalMatches = candidate.approvalKey?.let { imports.recordedApprovals(it, day, amount) }.orEmpty()
        if (approvalMatches.isNotEmpty()) return NotificationMatch(approvalMatches.singleOrNull(), 100)

        val scores = imports.recentRecorded(date.toString(), day, amount,
            candidate.createdAt - MATCH_WINDOW_MS, candidate.createdAt + MATCH_WINDOW_MS)
            .mapNotNull { recorded -> notificationScore(candidate, recorded)?.let { recorded.entryId to it } }
        val strongest = scores.filter { it.second >= AUTO_LINK_SCORE }
            .mapNotNull { it.first }.distinct().singleOrNull()
        val entryId = strongest?.takeUnless { cannotAddNotification(it, candidate) }
        return NotificationMatch(entryId, scores.maxOfOrNull { it.second })
    }

    private suspend fun reconcilePending(recorded: ImportCandidate, date: LocalDate, amount: Long) {
        val pending = imports.pendingMatches(date.toString(), amount,
            recorded.createdAt - MATCH_WINDOW_MS, recorded.createdAt + MATCH_WINDOW_MS, recorded.approvalKey)
        val entryId = requireNotNull(recorded.entryId)
        val matches = pending.mapNotNull { candidate ->
            val match = matchingNotifications(candidate, date, amount)
            candidate.takeIf { match.entryId == entryId }?.let { it to match.score }
        }
        val fuzzyCounts = matches.filter { it.second != 100 }.groupingBy { it.first.source to it.first.channel }.eachCount()
        val conflictingApprovals = matches.mapNotNull { it.first.approvalKey }.distinct().size > 1
        for ((candidate, score) in matches.sortedByDescending { it.second }) {
            if (score != 100 &&
                (fuzzyCounts[candidate.source to candidate.channel] != 1 ||
                    (conflictingApprovals && candidate.approvalKey != null) || cannotAddNotification(entryId, candidate))
            ) continue
            imports.update(candidate.copy(state = ImportState.LINKED, entryId = entryId,
                updatedAt = maxOf(recorded.createdAt, candidate.createdAt),
                reason = "같은 승인 내역에 연결했어요."))
        }
    }

    private suspend fun cannotAddNotification(entryId: String, candidate: ImportCandidate): Boolean =
        imports.hasNotificationFrom(entryId, candidate.source, candidate.channel) ||
            candidate.approvalKey?.let { imports.hasConflictingApproval(entryId, it) } == true

    private data class NotificationMatch(val entryId: String? = null, val score: Int? = null)

    fun paste(text: String, today: LocalDate = LocalDate.now(SEOUL)): ImportCandidate? =
        PaymentTextParser.parse(text)?.let { paste(it, today) }

    internal fun paste(parsed: ParsedPayment, today: LocalDate = LocalDate.now(SEOUL)): ImportCandidate {
        val explicit = parseDate(parsed.date)
        val date = explicit ?: parsed.shortDate?.let { suggestDate(it, today) }
        val reason = when {
            parsed.amount == null && date == null -> "승인금액과 결제일을 확인해 주세요."
            parsed.amount == null && explicit == null -> "승인금액을 확인해 주세요. 연도가 없어 날짜는 추정했어요."
            parsed.amount == null -> "승인금액을 확인해 주세요."
            date == null -> "결제일을 확인해 주세요."
            explicit == null -> "문자에 연도가 없어 날짜를 추정했어요. 저장 전에 확인해 주세요."
            else -> "가져올 내역을 확인해 주세요."
        }
        return ImportCandidate(
            id = UUID.randomUUID().toString(), source = CLIPBOARD, amount = parsed.amount,
            date = date?.toString(), merchant = parsed.merchant, state = ImportState.REVIEW,
            reason = reason, createdAt = System.currentTimeMillis(),
            approvalKey = approvalKey(parsed, explicit),
        )
    }

    fun preview(text: String): ParsedPayment? = PaymentTextParser.parse(text)

    suspend fun suggestedCategory(merchant: String?) = merchant?.let { ledger.categoryForMerchant(it) }

    suspend fun confirm(id: String, input: EntryInput): Boolean {
        val candidate = imports.find(id) ?: return false
        require(EntryValidation.validate(input).isValid)
        return confirm(candidate, LedgerEntry(
            kind = input.kind, amount = input.amount.toLong(), date = LocalDate.parse(input.date),
            category = input.category, title = input.title.trim(), memo = input.memo,
        ), rememberCategory = false)
    }

    suspend fun confirm(candidate: ImportCandidate, entry: LedgerEntry, rememberCategory: Boolean): Boolean =
        saveCandidate(candidate, entry, rememberCategory, allowSeparate = true) == ImportConfirmation.Saved

    suspend fun saveCandidate(
        candidate: ImportCandidate,
        entry: LedgerEntry,
        rememberCategory: Boolean,
        allowSeparate: Boolean,
    ): ImportConfirmation = database.withTransaction {
        val current = currentCandidate(candidate) ?: return@withTransaction ImportConfirmation.AlreadyProcessed
        if (!allowSeparate && entry.kind == EntryKind.EXPENSE) {
            val matches = ledger.matchingExpenses(entry.date.toEpochDay(), entry.amount)
            if (matches.isNotEmpty()) return@withTransaction ImportConfirmation.Compare(matches)
        }
        ledger.save(entry)
        val matchesApproval = current.date == entry.date.toString() && current.amount == entry.amount &&
            entry.kind == EntryKind.EXPENSE
        val recorded = current.copy(
            state = ImportState.RECORDED, entryId = entry.id,
            approvalKey = current.approvalKey.takeIf { matchesApproval },
            transactionMinute = current.transactionMinute.takeIf { matchesApproval },
            updatedAt = System.currentTimeMillis(),
        )
        imports.save(recorded)
        if (matchesApproval && current.source != CLIPBOARD) reconcilePending(recorded, entry.date, entry.amount)
        if (rememberCategory && current.merchant != null && entry.kind == EntryKind.EXPENSE) {
            ledger.rememberCategory(current.merchant, entry.category)
        }
        ImportConfirmation.Saved
    }

    suspend fun exclude(id: String) = database.withTransaction {
        val candidate = imports.find(id) ?: return@withTransaction
        if (candidate.state == ImportState.REVIEW) {
            imports.update(candidate.copy(state = ImportState.EXCLUDED, updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun reopen(id: String) = database.withTransaction {
        val candidate = imports.find(id) ?: return@withTransaction
        if (candidate.state == ImportState.EXCLUDED) {
            imports.update(candidate.copy(state = ImportState.REVIEW, reason = "복원한 내역이에요. 내용을 확인해 주세요.",
                updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun link(id: String, entryId: String): Boolean {
        val candidate = imports.find(id) ?: return false
        val date = parseDate(candidate.date) ?: return false
        val amount = candidate.amount ?: return false
        return link(candidate, entryId, date, amount)
    }

    suspend fun link(candidate: ImportCandidate, entryId: String, date: LocalDate, amount: Long): Boolean =
        database.withTransaction {
            val current = currentCandidate(candidate) ?: return@withTransaction false
            if (ledger.matchingExpenses(date.toEpochDay(), amount).none { it.id == entryId }) {
                return@withTransaction false
            }
            val sameApproval = date.toString() == current.date && amount == current.amount
            imports.save(current.copy(state = ImportState.LINKED, entryId = entryId,
                approvalKey = current.approvalKey.takeIf { sameApproval }, updatedAt = System.currentTimeMillis()))
            true
        }

    private suspend fun currentCandidate(candidate: ImportCandidate): ImportCandidate? {
        val stored = imports.find(candidate.id)
        return (stored ?: candidate.takeIf { it.source == CLIPBOARD })?.takeIf { it.state == ImportState.REVIEW }
    }

    private fun parseDate(value: String?): LocalDate? =
        value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun suggestDate(shortDate: String, today: LocalDate): LocalDate? {
        val monthDay = runCatching { MonthDay.parse("--$shortDate") }.getOrNull() ?: return null
        return sequenceOf(today.year, today.year - 1)
            .filter(monthDay::isValidYear).map(monthDay::atYear).firstOrNull { it <= today }
    }

    private fun approvalKey(parsed: ParsedPayment, date: LocalDate?): String? {
        val reference = parsed.approvalReference ?: return null
        val amount = parsed.amount ?: return null
        if (!parsed.eligibleForAutomaticEntry || date == null) return null
        return fingerprint(merchantKey(reference.issuer), reference.cardSuffix, "${reference.number}:$date:$amount")
    }

    private fun fingerprint(source: String, key: String, text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(listOf(source, key, text).joinToString("\u0000").toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    // Date and amount are checked by the indexed lookup. Delivery time never substitutes for a transaction time.
    private fun notificationScore(candidate: ImportCandidate, recorded: ImportCandidate): Int? {
        if (candidate.source == recorded.source && candidate.channel == recorded.channel) return null
        if (candidate.approvalKey != null && recorded.approvalKey != null &&
            candidate.approvalKey != recorded.approvalKey) return null
        val candidateMinute = candidate.transactionMinute ?: return null
        val recordedMinute = recorded.transactionMinute ?: return null
        val minutesApart = abs(candidateMinute - recordedMinute)
        val candidateMerchant = candidate.merchant?.let(::merchantForComparison).orEmpty()
        val recordedMerchant = recorded.merchant?.let(::merchantForComparison).orEmpty()
        if (candidateMerchant.isEmpty() || recordedMerchant.isEmpty()) return null
        val nameScore = when {
            candidateMerchant == recordedMerchant -> 25
            minOf(candidateMerchant.length, recordedMerchant.length) >= 4 &&
                (candidateMerchant.startsWith(recordedMerchant) || recordedMerchant.startsWith(candidateMerchant)) -> 15
            else -> 0
        }
        val timeScore = when (minutesApart) {
            0 -> 30
            1 -> 20
            else -> 0
        }
        val deliveryScore = if (abs(candidate.createdAt - recorded.createdAt) <= CLOSE_DELIVERY_MS) 4 else 0
        return (40 + nameScore + timeScore + deliveryScore).takeIf { it >= 65 }
    }

    private fun merchantForComparison(merchant: String): String =
        merchantKey(merchant).replace(COMPANY_MARKER, "").filter(Char::isLetterOrDigit)

    companion object {
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        private const val MATCH_WINDOW_MS = 10 * 60 * 1000L
        private const val CLOSE_DELIVERY_MS = 2 * 60 * 1000L
        private const val AUTO_LINK_SCORE = 95
        private val COMPANY_MARKER = Regex("""\(주\)|㈜|주식회사""")
        const val CLIPBOARD = "clipboard"
    }
}
