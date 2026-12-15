package com.timewatch.shared

import com.timewatch.shared.model.Overtime
import com.timewatch.shared.model.Rate
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.pay.Timesheet
import com.timewatch.shared.time.DaySplit
import com.timewatch.shared.time.Periods
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

class TimesheetTest {
    private val tz = TimeZone.of("America/New_York")
    private val now = LocalDateTime(2026, 12, 31, 0, 0).toInstant(tz)
    private fun at(d: Int, h: Int) = LocalDateTime(2026, 12, d, h, 0).toInstant(tz)
    private fun day(d: Int) = LocalDate(2026, 12, d)
    private var n = 0
    private fun entry(start: Instant, end: Instant, rate: String? = null, cents: Long? = null) = TimeEntry(
        id = "e${n++}", accountId = "a", start = start, end = end, note = "", pauses = emptyList(),
        work = WorkSelection(rateId = rate), hourlyRateCents = cents,
    )

    @Test
    fun overnightSplitsAtMidnightByDefault() {
        val ts = Timesheet(listOf(entry(at(14, 22), at(15, 2))), Periods(tz), now)
        assertEquals(2.hours, ts.daily()[day(14)])
        assertEquals(2.hours, ts.daily()[day(15)])
    }

    @Test
    fun overnightCanStayOnStartDay() {
        val ts = Timesheet(listOf(entry(at(14, 22), at(15, 2))), Periods(tz, daySplit = DaySplit.StartDay), now)
        assertEquals(4.hours, ts.daily()[day(14)])
        assertEquals(null, ts.daily()[day(15)])
    }

    @Test
    fun dayStartMovesTheBoundary() {
        // Day starts at 04:00: a 22:00–02:00 shift is entirely on the 14th.
        val periods = Periods(tz, dayStart = LocalTime(4, 0))
        val ts = Timesheet(listOf(entry(at(14, 22), at(15, 2))), periods, now)
        assertEquals(4.hours, ts.daily()[day(14)])
        assertEquals(day(14), periods.dateOf(at(15, 3)))
        assertEquals(day(15), periods.dateOf(at(15, 4)))
    }

    @Test
    fun dailyOvertimeIsPaidAtPercent() {
        val rate = Rate("r", "Std", 10000, false, Overtime(dailyMinutes = 8 * 60, weeklyMinutes = null, percent = 150))
        // 10 h at $100: 8 regular + 2 overtime at 150% = 800 + 300.
        val ts = Timesheet(listOf(entry(at(14, 7), at(14, 17), "r", 10000)), Periods(tz), now) { if (it == "r") rate else null }
        assertEquals(2.hours, ts.overtime(day(14), day(15)))
        assertEquals(30000L, ts.overtimeCents(day(14), day(15)))
        assertEquals(110_000, ts.amount(day(14), day(15)))
    }

    @Test
    fun weeklyOvertimeCountsEarlierDays() {
        val rate = Rate("r", "Std", 10000, false, Overtime(dailyMinutes = null, weeklyMinutes = 40 * 60, percent = 200))
        // Mon–Fri 9 h each = 45 h: the last 5 h (Friday) are overtime.
        val week = (14..18).map { entry(at(it, 8), at(it, 17), "r", 10000) }
        val ts = Timesheet(week, Periods(tz), now) { rate }
        assertEquals(Duration.ZERO, ts.overtime(day(14), day(18)))
        assertEquals(5.hours, ts.overtime(day(18), day(19)))
        // Friday: 4 h regular ($400) + 5 h at 200% ($1000).
        assertEquals(140_000, ts.amount(day(18), day(19)))
    }

    @Test
    fun noRateMeansNoAmount() {
        val ts = Timesheet(listOf(entry(at(14, 8), at(14, 9))), Periods(tz), now)
        assertEquals(null, ts.amount(day(14), day(15)))
        assertEquals(1.hours, ts.worked(day(14), day(15)))
    }
}
