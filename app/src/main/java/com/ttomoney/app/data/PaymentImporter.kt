package com.ttomoney.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import com.ttomoney.imports.PaymentTextParser
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

enum class ImportState { REVIEW, RECORDED, LINKED, EXCLUDED }

@Entity(tableName = "import_candidates")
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
)

@Dao
interface ImportDao {
    @Query("SELECT * FROM import_candidates WHERE state = 'REVIEW' ORDER BY createdAt DESC, id")
    fun observePending(): Flow<List<ImportCandidate>>

    @Query("SELECT * FROM import_candidates WHERE id = :id")
    suspend fun find(id: String): ImportCandidate?

    @Insert
    suspend fun insert(candidate: ImportCandidate)

    @Update
    suspend fun update(candidate: ImportCandidate)
}

class PaymentImporter(private val database: LedgerDatabase) {
    private val ledger = database.ledgerDao()
    private val imports = database.importDao()

    fun observePending() = imports.observePending()

    suspend fun receive(
        source: String,
        deliveryKey: String,
        receivedAt: Long,
        text: String,
        excludedKeywords: Set<String>,
    ): ImportCandidate? = import(source, deliveryKey, receivedAt, text, excludedKeywords, automatic = true)

    suspend fun paste(text: String): ImportCandidate? = import(
        "clipboard", "clipboard", System.currentTimeMillis(), text, emptySet(), automatic = false,
    )

    private suspend fun import(
        source: String,
        deliveryKey: String,
        receivedAt: Long,
        text: String,
        excludedKeywords: Set<String>,
        automatic: Boolean,
    ): ImportCandidate? {
        val receivedDate = if (automatic) Instant.ofEpochMilli(receivedAt).atZone(SEOUL).toLocalDate() else null
        val parsed = PaymentTextParser.parse(text, receivedDate?.toString()) ?: return null
        val id = fingerprint(source, deliveryKey, text)
        return database.withTransaction {
            imports.find(id)?.let { return@withTransaction it }
            val date = parseDate(parsed.date)
            val excluded = automatic && excludedKeywords.any { it.isNotBlank() && text.contains(it, ignoreCase = true) }
            val alreadyRecorded = date != null && parsed.amount != null &&
                ledger.matchingExpenses(date.toEpochDay(), parsed.amount).any {
                    parsed.merchant == null || it.title.equals(parsed.merchant, ignoreCase = true)
                }
            val reason = when {
                excluded -> "제외 키워드에 해당해요."
                !parsed.eligibleForAutomaticEntry -> "승인·취소·환불 여부를 확인해 주세요."
                parsed.amount == null || date == null || parsed.merchant == null -> "금액·거래일·가맹점을 확인해 주세요."
                alreadyRecorded -> "같은 결제가 이미 기록됐는지 확인해 주세요."
                !automatic -> "가져올 내역을 확인해 주세요."
                else -> null
            }
            val entry = if (reason == null && date != null && parsed.amount != null) {
                LedgerEntry(
                    kind = EntryKind.EXPENSE,
                    amount = parsed.amount,
                    date = date,
                    title = requireNotNull(parsed.merchant),
                    createdAt = receivedAt,
                    automatic = true,
                ).also { ledger.save(it) }
            } else null
            val candidate = ImportCandidate(
                id = id,
                source = source,
                amount = parsed.amount,
                date = date?.toString(),
                merchant = parsed.merchant,
                state = when {
                    excluded -> ImportState.EXCLUDED
                    entry != null -> ImportState.RECORDED
                    else -> ImportState.REVIEW
                },
                reason = reason,
                entryId = entry?.id,
                createdAt = receivedAt,
            )
            imports.insert(candidate)
            candidate
        }
    }

    /** A person reviewed the candidate and chose to create a separate entry. */
    suspend fun confirm(id: String, input: EntryInput): Boolean = database.withTransaction {
        val candidate = imports.find(id) ?: return@withTransaction false
        if (candidate.state != ImportState.REVIEW) return@withTransaction false
        require(EntryValidation.validate(input).isValid)
        val now = System.currentTimeMillis()
        val entry = LedgerEntry(
            kind = input.kind,
            amount = input.amount.toLong(),
            date = LocalDate.parse(input.date),
            category = input.category.ifBlank { "미분류" },
            title = input.title.trim(),
            memo = input.memo,
            createdAt = now,
        )
        ledger.save(entry)
        imports.update(candidate.copy(state = ImportState.RECORDED, entryId = entry.id, updatedAt = now))
        true
    }

    suspend fun exclude(id: String) = database.withTransaction {
        val candidate = imports.find(id) ?: return@withTransaction
        if (candidate.state == ImportState.REVIEW) {
            imports.update(candidate.copy(state = ImportState.EXCLUDED, updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun link(id: String, entryId: String): Boolean = database.withTransaction {
        val candidate = imports.find(id) ?: return@withTransaction false
        if (candidate.state != ImportState.REVIEW) return@withTransaction false
        val date = parseDate(candidate.date) ?: return@withTransaction false
        val amount = candidate.amount ?: return@withTransaction false
        if (ledger.matchingExpenses(date.toEpochDay(), amount).none { it.id == entryId }) {
            return@withTransaction false
        }
        imports.update(candidate.copy(state = ImportState.LINKED, entryId = entryId, updatedAt = System.currentTimeMillis()))
        true
    }

    private fun parseDate(value: String?): LocalDate? =
        value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun fingerprint(source: String, key: String, text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(listOf(source, key, text).joinToString("\u0000").toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
