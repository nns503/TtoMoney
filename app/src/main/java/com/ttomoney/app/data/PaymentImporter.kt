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
import kotlinx.coroutines.flow.Flow

enum class ImportState { REVIEW, RECORDED, LINKED, EXCLUDED }

@Entity(tableName = "import_candidates", indices = [Index("approvalKey")])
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
        WHERE c.approvalKey = :key AND e.kind = 'EXPENSE' AND e.date = :day AND e.amount = :amount
        LIMIT 1""")
    suspend fun recordedApproval(key: String, day: Long, amount: Long): String?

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
            val matched = if (!excluded && key != null && date != null && parsed.amount != null) {
                imports.recordedApproval(key, date.toEpochDay(), parsed.amount)
            } else null
            val possibleDuplicate = date != null && parsed.amount != null &&
                ledger.matchingExpenses(date.toEpochDay(), parsed.amount).isNotEmpty()
            val reason = when {
                merchantExcluded -> "제외한 가맹점이에요."
                keywordExcluded -> "제외 키워드에 해당해요."
                matched != null -> "같은 승인 내역에 연결했어요."
                !parsed.eligibleForAutomaticEntry -> "승인·취소·환불 여부를 확인해 주세요."
                parsed.amount == null || date == null || parsed.merchant == null -> "금액·거래일·가맹점을 확인해 주세요."
                possibleDuplicate -> "같은 결제가 이미 기록됐는지 확인해 주세요."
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
            val candidate = ImportCandidate(
                id = id, source = source, amount = parsed.amount, date = date?.toString(),
                merchant = parsed.merchant,
                state = when {
                    excluded -> ImportState.EXCLUDED
                    matched != null -> ImportState.LINKED
                    entry != null -> ImportState.RECORDED
                    else -> ImportState.REVIEW
                },
                reason = reason, entryId = entry?.id ?: matched, createdAt = receivedAt, approvalKey = key,
            )
            imports.insert(candidate)
            candidate
        }
    }

    fun paste(text: String, today: LocalDate = LocalDate.now(SEOUL)): ImportCandidate? {
        val parsed = PaymentTextParser.parse(text) ?: return null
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
        imports.save(current.copy(state = ImportState.RECORDED, entryId = entry.id,
            approvalKey = current.approvalKey.takeIf { matchesApproval }, updatedAt = System.currentTimeMillis()))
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

    companion object {
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        const val CLIPBOARD = "clipboard"
    }
}
