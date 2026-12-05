package com.ttomoney.app.ui

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class LedgerPeriod(val label: String) {
    DAY("일간"), WEEK("주간"), MONTH("월간"), YEAR("연간");

    fun start(anchor: LocalDate): LocalDate = when (this) {
        DAY -> anchor
        WEEK -> anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        MONTH -> anchor.withDayOfMonth(1)
        YEAR -> anchor.withDayOfYear(1)
    }

    fun endExclusive(anchor: LocalDate): LocalDate = when (this) {
        DAY -> start(anchor).plusDays(1)
        WEEK -> start(anchor).plusWeeks(1)
        MONTH -> start(anchor).plusMonths(1)
        YEAR -> start(anchor).plusYears(1)
    }

    fun shift(anchor: LocalDate, count: Long): LocalDate = when (this) {
        DAY -> anchor.plusDays(count)
        WEEK -> anchor.plusWeeks(count)
        MONTH -> anchor.withDayOfMonth(1).plusMonths(count)
        YEAR -> anchor.withDayOfYear(1).plusYears(count)
    }

    fun title(anchor: LocalDate): String = when (this) {
        DAY -> "${anchor.year}.${anchor.monthValue}.${anchor.dayOfMonth}"
        WEEK -> "${start(anchor).monthValue}.${start(anchor).dayOfMonth} – ${endExclusive(anchor).minusDays(1).monthValue}.${endExclusive(anchor).minusDays(1).dayOfMonth}"
        MONTH -> "${anchor.year}년 ${anchor.monthValue}월"
        YEAR -> "${anchor.year}년"
    }
}
