package com.ttomoney.app

import com.ttomoney.app.ui.LedgerPeriod
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class LedgerPeriodTest {
    @Test fun weekStartsMondayAcrossMonthAndYearBoundaries() {
        val anchor = LocalDate.of(2027, 1, 1)
        assertEquals(LocalDate.of(2026, 12, 28), LedgerPeriod.WEEK.start(anchor))
        assertEquals(LocalDate.of(2027, 1, 4), LedgerPeriod.WEEK.endExclusive(anchor))
    }

    @Test fun leapFebruaryUsesExclusiveMarchBoundary() {
        assertEquals(LocalDate.of(2024, 3, 1), LedgerPeriod.MONTH.endExclusive(LocalDate.of(2024, 2, 29)))
    }

    @Test fun monthNavigationDoesNotSkipShortMonths() {
        assertEquals(LocalDate.of(2026, 2, 1), LedgerPeriod.MONTH.shift(LocalDate.of(2026, 1, 31), 1))
        assertEquals(LocalDate.of(2025, 12, 1), LedgerPeriod.MONTH.shift(LocalDate.of(2026, 1, 31), -1))
    }
}
