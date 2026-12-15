package com.timewatch.shared

import com.timewatch.shared.model.Pause
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.totalWorked
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import com.timewatch.shared.time.formatClockHm
import com.timewatch.shared.time.formatHms
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class TimeEntryTest {
    private val tz = TimeZone.of("America/New_York")
    private val periods = Periods(tz)
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Instant =
        LocalDateTime(y, mo, d, h, mi).toInstant(tz)

    private fun entry(start: Instant, end: Instant?, vararg pauses: Pair<Instant, Instant?>) = TimeEntry(
        id = "e", accountId = "a", start = start, end = end, note = "",
        pauses = pauses.mapIndexed { i, (s, e) -> Pause("p$i", "e", s, e) },
    )

    @Test
    fun breaksAreSubtractedFromWorkedTime() {
        val e = entry(at(2026, 3, 2, 8), at(2026, 3, 2, 17), at(2026, 3, 2, 12) to at(2026, 3, 2, 12, 30))
        assertEquals(8.hours + 30.minutes, e.worked(at(2026, 3, 2, 18)))
        assertEquals(30.minutes, e.paused(at(2026, 3, 2, 18)))
    }

    @Test
    fun runningEntryAndRunningBreakUseNow() {
        val now = at(2026, 3, 2, 10)
        val e = entry(at(2026, 3, 2, 8), null, at(2026, 3, 2, 9, 45) to null)
        assertEquals(1.hours + 45.minutes, e.worked(now))
        assertEquals(15.minutes, e.currentPauseElapsed(now))
    }

    @Test
    fun overnightEntryIsSplitAcrossDays() {
        val e = entry(at(2026, 3, 2, 22), at(2026, 3, 3, 2))
        val now = at(2026, 3, 4, 0)
        assertEquals(2.hours, listOf(e).totalWorked(periods.day(LocalDate(2026, 3, 2)), now))
        assertEquals(2.hours, listOf(e).totalWorked(periods.day(LocalDate(2026, 3, 3)), now))
    }

    @Test
    fun weekStartsOnConfiguredDay() {
        val wed = LocalDate(2026, 12, 16)
        assertEquals(LocalDate(2026, 12, 14), Periods(tz).weekStart(wed))
        assertEquals(LocalDate(2026, 12, 13), Periods(tz, DayOfWeek.SUNDAY).weekStart(wed))
    }

    @Test
    fun dstDayIsTwentyThreeHours() {
        assertEquals(23.hours, periods.day(LocalDate(2026, 3, 8)).duration)
    }

    @Test
    fun formatting() {
        val d = 7.hours + 5.minutes + 9.seconds
        assertEquals("7:05:09", d.formatHms())
        assertEquals("7h 05m", d.formatHm())
        assertEquals("7:05", d.formatClockHm())
        assertEquals("7.09", d.formatDecimalHours())
    }
}
