package com.ttomoney.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import android.content.ClipData
import android.content.ClipboardManager
import java.time.LocalDate
import java.time.ZoneId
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

    @Test fun samsungApprovalFillsTheDraftAndShowsThatTheYearWasInferred() {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("기록 추가").fetchSemanticsNodes().isNotEmpty()
        }
        val day = LocalDate.now(ZoneId.of("Asia/Seoul")).minusDays(2)
        val monthDay = day.toString().drop(5).replace('-', '/')
        compose.onNodeWithContentDescription("기록 추가").performClick()
        screenshot("record-editor-light.png")
        compose.runOnIdle {
            compose.activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData.newPlainText("테스트 결제",
                    "삼성1234승인 김*\n11,901원 일시불\n$monthDay 19:49 (주)샘플가맹점\n누적269,172원"),
            )
        }
        compose.onNodeWithText("결제 문구 붙여넣기").performClick()
        field("금액").assertTextContains("11901")
        field("내용").assertTextContains("(주)샘플가맹점")
        compose.onNodeWithText("기기 AI로 가맹점 찾기").assertDoesNotExist()
        compose.onNodeWithText(day.toString()).assertIsDisplayed()
        compose.onNodeWithText("문자에 연도가 없어 날짜를 추정했어요. 저장 전에 확인해 주세요.").assertIsDisplayed()
        screenshot("record-editor-paste.png")
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("(주)샘플가맹점").assertDoesNotExist()
    }

    @Test fun localAiIsOptionalAndDoesNotOverwriteTheDraft() {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("기록 추가").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("기록 추가").performClick()
        val date = LocalDate.now(ZoneId.of("Asia/Seoul"))
        compose.runOnIdle {
            compose.activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData.newPlainText("가상 결제", "결제 완료 3,700원\n$date\n구매한 곳은 오후커피"),
            )
        }
        compose.onNodeWithText("결제 문구 붙여넣기").performClick()
        field("금액").assertTextContains("3700")
        compose.onNodeWithText(date.toString()).assertIsDisplayed()
        compose.onNodeWithText("기기 AI로 가맹점 찾기").performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithText("기기 AI로 가맹점을 찾는 중…").fetchSemanticsNodes().isEmpty()
        }
        field("금액").assertTextContains("3700")
        compose.onNodeWithText("오후커피", useUnmergedTree = true).assertDoesNotExist()
        field("내용").performTextInput("직접 가맹점 입력")
        field("내용").assertTextContains("직접 가맹점 입력")
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("직접 가맹점 입력").assertDoesNotExist()
    }

    @Test fun pastedPaymentPreviewCanLinkToAnExistingExpense() {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("기록 추가").fetchSemanticsNodes().isNotEmpty()
        }
        val target = "붙여넣기 테스트"
        val description = "$target, 지출 12,345원, 미분류, 직접 입력"
        val today = LocalDate.now(ZoneId.of("Asia/Seoul"))
        fun putClipboard(merchant: String) = compose.runOnIdle {
            compose.activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData.newPlainText("결제", "카드 승인 12,345원\n$today\n가맹점: $merchant")
            )
        }
        compose.onNodeWithContentDescription("기록 추가").performClick()
        putClipboard(target)
        compose.onNodeWithText("결제 문구 붙여넣기").performClick()
        field("금액").assertTextContains("12345")
        field("내용").assertTextContains(target)
        compose.onNodeWithText("저장").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("기록 추가").performClick()
        putClipboard("별칭")
        compose.onNodeWithText("결제 문구 붙여넣기").performClick()
        field("내용").assertTextContains("별칭")
        compose.onNodeWithText("저장").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("같은 결제인가요?").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("$target 12,345에 연결").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("기존 거래에 연결했어요.").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription(description).assertCountEquals(1)
        compose.onNodeWithText("별칭").assertDoesNotExist()
        compose.onNodeWithContentDescription(description).performClick()
        compose.onNodeWithText("삭제").performClick()
    }

    @Test fun createEditUndoAndThemeSurviveActivityRecreation() {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("기록 추가").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("화면 모드").performClick()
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
        compose.onNodeWithText("화면 모드").performClick()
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
