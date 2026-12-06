package com.ttomoney.app

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerEntry
import com.ttomoney.app.data.LedgerShare
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LedgerShareTest {
    @Test fun providerSharesOnlyTheRequestedPeriodAndOmitsPrivateFields() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val start = LocalDate.of(2026, 6, 1)
        val end = start.plusMonths(1)
        val entries = listOf(
            LedgerEntry(kind = EntryKind.EXPENSE, amount = 12000, date = start,
                title = "<script>상점</script>", category = "음식 & 음료", memo = "공유 금지 문구", photos = listOf("memo.png")),
            LedgerEntry(kind = EntryKind.INCOME, amount = 30000, date = end.minusDays(1), title = "수입"),
            LedgerEntry(kind = EntryKind.EXPENSE, amount = 500, date = end, title = "다음 달 지출"),
        )
        val intent = LedgerShare.intent(context, start, end, entries)
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("text/html", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val uri = requireNotNull(intent.clipData).getItemAt(0).uri
        assertEquals("content", uri.scheme)
        val document = requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() }
        assertTrue(document.contains("수입 30,000원 · 지출 12,000원"))
        assertTrue(document.contains("2026-06-01 ~ 2026-06-30 · 2건"))
        assertTrue(document.contains("&lt;script&gt;상점&lt;/script&gt;"))
        assertTrue(document.contains("음식 &amp; 음료"))
        listOf("<script>", "공유 금지 문구", "memo.png", "다음 달 지출").forEach { assertFalse(document.contains(it)) }
    }
}
