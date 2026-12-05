package com.ttomoney.app

import com.ttomoney.app.data.EntryInput
import com.ttomoney.app.data.EntryValidation
import org.junit.Assert.*
import org.junit.Test

class EntryValidationTest {
    @Test fun acceptsWholeWonAndLeapDay() {
        assertTrue(EntryValidation.validate(EntryInput(amount = "12000", date = "2024-02-29")).isValid)
    }

    @Test fun rejectsInvalidMoneyWithoutRounding() {
        listOf("", "0", "-1", "1.5", "1,000", "abc", "999999999999999999999").forEach { amount ->
            assertNotNull("Expected rejection for $amount", EntryValidation.validate(EntryInput(amount = amount)).amount)
        }
    }

    @Test fun rejectsImpossibleCalendarDates() {
        listOf("2025-02-29", "2026-11-31", "2026-13-01", "").forEach { date ->
            assertNotNull(EntryValidation.validate(EntryInput(amount = "1000", date = date)).date)
        }
    }
}
