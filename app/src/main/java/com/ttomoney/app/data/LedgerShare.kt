package com.ttomoney.app.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

internal object LedgerShare {
    fun intent(context: Context, start: LocalDate, endExclusive: LocalDate, entries: List<LedgerEntry>): Intent {
        val root = File(context.cacheDir, "ledger-shares")
        val expiry = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        root.listFiles()?.filter { it.lastModified() < expiry }?.forEach { it.deleteRecursively() }
        val folder = File(root, UUID.randomUUID().toString())
        check(folder.mkdirs())
        val name = "또머니_${start}_${endExclusive.minusDays(1)}.html"
        val file = File(folder, name)
        try {
            file.writeText(document(start, endExclusive, entries))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.shares", file)
            return Intent(Intent.ACTION_SEND).apply {
                type = "text/html"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (error: Exception) {
            folder.deleteRecursively()
            throw error
        }
    }

    fun document(start: LocalDate, endExclusive: LocalDate, entries: List<LedgerEntry>): String {
        require(start < endExclusive)
        val selected = entries.filter { it.date >= start && it.date < endExclusive }
            .sortedWith(compareByDescending<LedgerEntry> { it.date }.thenByDescending { it.createdAt })
        val income = selected.filter { it.kind == EntryKind.INCOME }.sumOf { it.amount }
        val expense = selected.filter { it.kind == EntryKind.EXPENSE }.sumOf { it.amount }
        val amount = NumberFormat.getIntegerInstance(Locale.KOREA)
        val last = endExclusive.minusDays(1)
        return buildString {
            appendLine("""
                <!doctype html>
                <html lang="ko"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'">
                <title>또머니 가계부</title>
                <style>
                body{margin:24px auto;padding:0 16px;max-width:920px;font:16px system-ui;color:#171b18;background:white}
                table{width:100%;border-collapse:collapse;font-size:.9rem}
                th,td{padding:8px 4px;border-bottom:1px solid #dce4dd;text-align:left;overflow-wrap:anywhere}
                .amount{text-align:right;white-space:nowrap}
                </style></head><body>
                <h1>또머니 가계부</h1>
                <p>${if (start == last) start else "$start ~ $last"} · ${selected.size}건</p>
                <p>수입 ${amount.format(income)}원 · 지출 ${amount.format(expense)}원</p>
                <table><thead><tr><th>날짜</th><th>구분</th><th>분류</th><th>내용</th><th class="amount">금액</th></tr></thead><tbody>
            """.trimIndent())
            selected.forEach { entry ->
                append("<tr><td>${entry.date}</td><td>${entry.kind.label}</td>")
                append("<td>${entry.category.escapeHtml()}</td><td>${entry.displayTitle.escapeHtml()}</td>")
                val sign = if (entry.kind == EntryKind.INCOME) "+" else "−"
                appendLine("<td class=\"amount\">$sign${amount.format(entry.amount)}</td></tr>")
            }
            appendLine("</tbody></table></body></html>")
        }
    }
}

private fun String.escapeHtml() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&#39;")
