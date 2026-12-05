package com.ttomoney.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerEntry
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoDisplayTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun savedPngAndJpegRenderInDetailsAndExpandedPreviewAfterRecreation() {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("기록 추가").fetchSemanticsNodes().isNotEmpty()
        }
        val app = compose.activity.application as TtoMoneyApplication
        val ledger = app.database.ledgerDao()
        val fixtures = listOf(
            Bitmap.CompressFormat.PNG to (48 to 32),
            Bitmap.CompressFormat.JPEG to (2400 to 1600),
        )
        val photos = fixtures.map { "${UUID.randomUUID()}.image" }
        val entry = LedgerEntry(
            kind = EntryKind.EXPENSE,
            amount = 9800,
            date = LocalDate.now(ZoneId.of("Asia/Seoul")),
            title = "사진 표시 테스트",
            photos = photos,
        )
        try {
            photos.zip(fixtures).forEach { (name, fixture) ->
                val (format, size) = fixture
                val bitmap = Bitmap.createBitmap(size.first, size.second, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.GREEN)
                    app.repository.photoStore.file(name).outputStream().use {
                        assertTrue(bitmap.compress(format, 90, it))
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            runBlocking { ledger.save(entry) }
            compose.activityRule.scenario.recreate()
            val description = "사진 표시 테스트, 지출 9,800원, 미분류, 직접 입력"
            compose.waitUntil(10_000) {
                compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription(description).performClick()
            val photoNodes = compose.onAllNodesWithContentDescription("첨부 사진", useUnmergedTree = true)
            compose.waitUntil(10_000) { photoNodes.fetchSemanticsNodes().size == 2 }
            for (index in photos.indices) {
                photoNodes[index].performClick()
                val expanded = "확대된 첨부 사진"
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithContentDescription(expanded).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithContentDescription(expanded).assertIsDisplayed()
                compose.onNodeWithText("닫기").performClick()
            }
        } finally {
            runBlocking {
                ledger.delete(entry.id)
                app.repository.photoStore.remove(photos)
            }
        }
    }
}
