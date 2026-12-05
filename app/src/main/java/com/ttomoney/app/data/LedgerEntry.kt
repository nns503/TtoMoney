package com.ttomoney.app.data

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import java.time.LocalDate
import java.util.UUID
import org.json.JSONArray

enum class EntryKind(val label: String) { EXPENSE("지출"), INCOME("수입") }

@Entity(tableName = "entries")
data class LedgerEntry(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val kind: EntryKind,
    val amount: Long,
    val date: LocalDate,
    val category: String = "미분류",
    val title: String = "",
    val memo: String = "",
    val photos: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val automatic: Boolean = false,
) {
    val displayTitle: String get() = title.ifBlank { "내용 없음" }
}

class LedgerConverters {
    @TypeConverter fun dateToLong(date: LocalDate): Long = date.toEpochDay()
    @TypeConverter fun longToDate(value: Long): LocalDate = LocalDate.ofEpochDay(value)
    @TypeConverter fun kindToString(kind: EntryKind): String = kind.name
    @TypeConverter fun stringToKind(value: String): EntryKind = EntryKind.valueOf(value)
    @TypeConverter fun photosToString(photos: List<String>): String = JSONArray(photos).toString()
    @TypeConverter fun stringToPhotos(value: String): List<String> {
        val array = JSONArray(value)
        return List(array.length()) { array.getString(it) }
    }
}

data class EntryInput(
    val kind: EntryKind = EntryKind.EXPENSE,
    val amount: String = "",
    val date: String = LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).toString(),
    val category: String = "미분류",
    val title: String = "",
    val memo: String = "",
)

data class InputErrors(val amount: String? = null, val date: String? = null) {
    val isValid: Boolean get() = amount == null && date == null
}

object EntryValidation {
    const val MAX_AMOUNT = 999_999_999_999L
    fun validate(input: EntryInput): InputErrors {
        val amount = input.amount.toLongOrNull()
        val validAmount = input.amount.matches(Regex("[0-9]+")) &&
            amount != null && amount in 1..MAX_AMOUNT
        val validDate = runCatching { LocalDate.parse(input.date) }.isSuccess
        return InputErrors(
            amount = if (validAmount) null else "1~999,999,999,999 사이의 정수 금액을 입력해 주세요.",
            date = if (validDate) null else "올바른 날짜를 선택해 주세요.",
        )
    }
}
