package com.ttomoney.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerEntry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LedgerScenarioTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val app get() = compose.activity.application as TtoMoneyApplication
    private val today get() = LocalDate.now(ZoneId.of("Asia/Seoul"))
    private val seededEntries = mutableListOf<String>()

    @After fun removeFixtures() = runBlocking {
        val ledger = app.database.ledgerDao()
        seededEntries.forEach { ledger.delete(it) }
    }

    private fun seed(entry: LedgerEntry) {
        seededEntries.add(entry.id)
        runBlocking { app.database.ledgerDao().save(entry) }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForLedger() {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("기록 추가").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    @Test fun homeShowsMonthlyTotalsAndOpensTodayHistory() {
        seed(LedgerEntry(kind = EntryKind.EXPENSE, amount = 3750, date = today, title = "홈 테스트 결제"))
        waitForLedger()
        compose.onNodeWithText("홈").assertIsSelected()
        compose.onNodeWithText("이번 달").assertIsDisplayed()
        waitForText("−3,750")
        waitForText("3,750")
        compose.onNodeWithText("홈 테스트 결제").assertIsDisplayed()
        compose.onNodeWithText("오늘 내역").performClick()
        compose.onNodeWithText("내역").assertIsSelected()
        waitForText("1건의 내역")
        compose.onNodeWithText("일간").assertIsSelected()
        compose.onNodeWithText("홈").performClick()
        compose.onNodeWithText("이번 달").assertIsDisplayed()
    }

    @Test fun previousMonthHasSeparateTotalsAndTodayRestoresTheCurrentMonth() {
        val current = today.withDayOfMonth(1)
        val lastDayOfPreviousMonth = current.minusDays(1)
        seed(LedgerEntry(kind = EntryKind.EXPENSE, amount = 42100, date = lastDayOfPreviousMonth, title = "전월 지출"))
        seed(LedgerEntry(kind = EntryKind.INCOME, amount = 75600, date = lastDayOfPreviousMonth, title = "전월 수입"))
        seed(LedgerEntry(kind = EntryKind.EXPENSE, amount = 1100, date = current, title = "당월 지출"))
        waitForLedger()
        compose.onNodeWithText("내역").performClick()

        compose.onNodeWithContentDescription("이전 기간").performClick()
        waitForText("2건의 내역")
        compose.onNodeWithText("75,600").assertIsDisplayed()
        compose.onNodeWithText("42,100").assertIsDisplayed()
        compose.onNodeWithText("당월 지출").assertDoesNotExist()
        compose.onNodeWithText("오늘로").performClick()
        waitForText("1건의 내역")
        compose.onNodeWithText("1,100").assertIsDisplayed()
        compose.onNodeWithText("전월 지출").assertDoesNotExist()
    }

    @Test fun calendarExpandsInHistoryAndJumpsToASelectedDay() {
        val month = today.withDayOfMonth(1)
        val target = month.withDayOfMonth(if (today.dayOfMonth < 15) 23 else 4)
        for (day in 1 until month.lengthOfMonth()) {
            val date = month.withDayOfMonth(day)
            seed(LedgerEntry(kind = EntryKind.EXPENSE, amount = 1700, date = date,
                title = if (date == target) "달력 이동 대상" else "달력 테스트 $day"))
        }
        waitForLedger()
        compose.onNodeWithText("내역").performClick()
        compose.onNodeWithContentDescription(today.toString()).assertIsSelected()
        compose.onNodeWithContentDescription(target.toString()).assertDoesNotExist()

        compose.onNodeWithText("달력 펼치기").performClick()
        compose.onNodeWithContentDescription(target.toString()).performClick()
        waitForText("달력 이동 대상")
        compose.onNodeWithText("달력 이동 대상").assertIsDisplayed()
        compose.onNodeWithText("달력 접기").assertIsNotDisplayed()

        compose.onNodeWithText("맨 위로").performClick()
        compose.onNodeWithText("달력 접기").performClick()
        compose.onNodeWithContentDescription(target.toString()).assertIsSelected()

        compose.onNodeWithText("주간").performClick()
        compose.onNodeWithText("달력 펼치기").assertIsDisplayed()
        compose.onNodeWithText("${target.year}년 ${target.monthValue}월").performClick()
        compose.onNodeWithText("이동할 월 선택").assertIsDisplayed()
        val otherMonth = if (month.monthValue == 1) 2 else month.monthValue - 1
        compose.onNodeWithText("${otherMonth}월").performClick()
        compose.onNodeWithText("${month.year}년 ${otherMonth}월").assertIsDisplayed()
        compose.onNodeWithText("월간").assertIsSelected()
    }

    @Test fun longPressDeletionConfirmsBeforeRemovingOnlyTheSelectedRecords() {
        seed(LedgerEntry(kind = EntryKind.EXPENSE, amount = 1200, date = today, title = "선택할 기록"))
        seed(LedgerEntry(kind = EntryKind.EXPENSE, amount = 1400, date = today, title = "남길 기록"))
        waitForLedger()
        compose.onNodeWithText("내역").performClick()
        waitForText("2건의 내역")
        compose.onNodeWithText("선택할 기록").performTouchInput { longClick() }
        compose.onNodeWithText("1건 삭제").performClick()
        compose.onNodeWithText("1건을 삭제할까요?").assertIsDisplayed()
        compose.onNodeWithText("삭제").performClick()
        waitForText("1건의 내역")
        compose.onNodeWithText("남길 기록").assertIsDisplayed()
        compose.onNodeWithText("선택할 기록").assertDoesNotExist()
    }

    @Test fun settingsCanPreviewScopedDeletionAndStatisticsUseConfirmedRecords() {
        val thisMonth = today.withDayOfMonth(1)
        seed(LedgerEntry(kind = EntryKind.EXPENSE, amount = 1100, date = thisMonth, category = "교통"))
        seed(LedgerEntry(kind = EntryKind.INCOME, amount = 4900, date = thisMonth))
        seed(LedgerEntry(kind = EntryKind.EXPENSE, amount = 900, date = thisMonth.minusDays(1), category = "식비"))
        waitForLedger()
        compose.onNodeWithText("통계").performClick()
        waitForText("+3,800")
        compose.onNodeWithContentDescription("이전 달 통계").performClick()
        waitForText("−900")
        compose.onNodeWithText("분류별 지출").performClick()
        compose.onNodeWithText("총 지출").assertIsDisplayed()
        compose.onNodeWithText("식비").assertIsDisplayed()
        compose.onNodeWithText("100.0%").assertIsDisplayed()
        compose.onNodeWithText("순금액").assertDoesNotExist()
        compose.onNodeWithContentDescription("이전 달 통계").performClick()
        compose.onNodeWithText("이달의 지출 기록이 없어요.").assertIsDisplayed()
        compose.onNodeWithContentDescription("다음 달 통계").performClick()

        compose.onNodeWithText("지출 추이").performClick()
        compose.onNodeWithText("최근 6개월 월간 지출").assertIsDisplayed()
        compose.onNodeWithText("3개월").performClick()
        compose.onNodeWithText("최근 3개월 월간 지출").assertIsDisplayed()
        compose.onNodeWithText("12개월").performClick()
        compose.onNodeWithText("최근 12개월 월간 지출").assertIsDisplayed()

        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("Copyright © 2026 nsleep. All rights reserved.").assertIsDisplayed()
        compose.onNodeWithText("기록 삭제").performClick()
        compose.onNodeWithText("특정 월").performClick()
        compose.onNodeWithText("삭제 범위 확인").performClick()
        compose.onNodeWithText("2건을 삭제할까요?").assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("전체").performClick()
        compose.onNodeWithText("삭제 범위 확인").performClick()
        compose.onNodeWithText("3건을 삭제할까요?").assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        org.junit.Assert.assertEquals(3, runBlocking { app.database.ledgerDao().getEntries().size })
    }

    @Test fun invalidAmountCanBeCorrectedWithoutLosingTitleOrMemo() {
        waitForLedger()
        compose.onNodeWithContentDescription("기록 추가").performClick()
        field("내용").performTextInput("입력 복구 테스트")
        field("메모").performTextInput("유지할 메모")
        field("금액").performTextInput("0")
        compose.onNodeWithText("저장").performClick()
        compose.onNodeWithText("1~999,999,999,999 사이의 정수 금액을 입력해 주세요.").assertExists()
        field("내용").assertTextContains("입력 복구 테스트")
        field("메모").assertTextContains("유지할 메모")

        field("금액").performTextReplacement("7100")
        compose.onNodeWithText("저장").performClick()
        val description = "입력 복구 테스트, 지출 7,100원, 미분류, 직접 입력"
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
        val entry = runBlocking { app.database.ledgerDao().getEntries().single { it.title == "입력 복구 테스트" } }
        seededEntries.add(entry.id)
        compose.onNodeWithContentDescription(description).performClick()
        compose.onNodeWithText("유지할 메모").assertIsDisplayed()
    }

    @Test fun dismissingBannerKeepsCandidateAndRestoringExclusionDoesNotChangeTotal() {
        val original = LedgerEntry(kind = EntryKind.EXPENSE, amount = 6500, date = today, title = "확정 거래")
        seed(original)
        val source = "com.shcard.smartpay"
        val candidate = runBlocking {
            requireNotNull(app.paymentImporter.receive(
                source = source, deliveryKey = "inbox-test-${original.id}", receivedAt = Instant.now().toEpochMilli(),
                text = "카드 승인 6,500원\n$today\n가맹점: 확인 필요한 결제", excludedKeywords = emptySet(),
            ))
        }
        try {
            compose.onNodeWithText("내역").performClick()
            waitForText("확인할 내역 1건")
            compose.onNodeWithText("닫기").performClick()
            compose.onNodeWithText("확인할 내역 1건").assertDoesNotExist()
            compose.onNodeWithText("6,500").assertIsDisplayed()
            compose.onNodeWithText("확인함").performClick()
            waitForText("대기 1")
            compose.onNodeWithText("확인 필요한 결제").performClick()
            compose.onNodeWithText("이번만 제외").performClick()
            waitForText("제외 1")
            compose.onNodeWithText("제외 1").performClick()
            compose.onNodeWithText("확인 필요한 결제").performClick()
            compose.onNodeWithText("확인함으로 복원").performClick()
            waitForText("대기 1")
            compose.onNodeWithText("내역").performClick()
            waitForText("1건의 내역")
            compose.onNodeWithText("6,500").assertIsDisplayed()
        } finally {
            runBlocking { app.paymentImporter.link(candidate.id, original.id) }
        }
    }
}
