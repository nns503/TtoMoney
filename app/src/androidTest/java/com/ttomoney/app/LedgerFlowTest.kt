package com.ttomoney.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import java.io.File
import androidx.core.view.WindowCompat
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LedgerFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))
    private fun record() = compose.onNode(hasContentDescription("동네마트, 지출 28,000원, 미분류, 직접 입력"))
    private fun screenshot(name: String) {
        compose.waitForIdle()
        // Compose idleness does not wait for the separate System UI bar-color animation.
        android.os.SystemClock.sleep(350)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(instrumentation.targetContext.filesDir, name).outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    @Test fun createEditUndoAndThemeSurviveActivityRecreation() {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("기록 추가").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("라이트").performClick()
        compose.onNodeWithText("내역").performClick()
        compose.onNodeWithContentDescription("기록 추가").performClick()
        field("금액").performTextInput("28000")
        field("내용").performTextInput("동네마트")
        field("메모").performTextInput("주말 식재료")
        compose.onNodeWithText("저장").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("동네마트, 지출 28,000원, 미분류, 직접 입력").fetchSemanticsNodes().isNotEmpty() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("동네마트, 지출 28,000원, 미분류, 직접 입력").fetchSemanticsNodes().isNotEmpty() }
        screenshot("ledger-light.png")
        record().performClick()
        compose.onNodeWithText("주말 식재료").assertExists()
        compose.onNodeWithText("수정").performClick()
        field("금액").performTextReplacement("30000")
        compose.onNodeWithText("저장").performClick()
        val edited = compose.onNodeWithContentDescription("동네마트, 지출 30,000원, 미분류, 직접 입력")
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("동네마트, 지출 30,000원, 미분류, 직접 입력").fetchSemanticsNodes().isNotEmpty() }
        edited.performClick()
        compose.onNodeWithText("삭제").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("실행 취소").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("실행 취소").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("동네마트, 지출 30,000원, 미분류, 직접 입력").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("다크").performClick()
        compose.waitForIdle()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("다크").assertIsSelected()
        compose.runOnIdle {
            val window = compose.activity.window
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            assertFalse(controller.isAppearanceLightStatusBars)
            assertFalse(controller.isAppearanceLightNavigationBars)
        }
        screenshot("settings-dark.png")
        compose.onNodeWithText("라이트").performClick()
        compose.onNodeWithText("내역").performClick()
        edited.performClick()
        compose.onNodeWithText("삭제").performClick()
    }
}
