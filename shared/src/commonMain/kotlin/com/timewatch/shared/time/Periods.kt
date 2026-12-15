package com.timewatch.shared.time

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** How worked time that crosses a day boundary is counted. */
enum class DaySplit {
    /** Time is counted on the day it was worked (an overnight shift is split across two days). */
    AtBoundary,

    /** The whole entry counts on the day it started. */
    StartDay,
}

/**
 * Calendar periods (day, week, month, year) expressed as absolute [TimeRange]s
 * in the user's local time zone. Handles DST because day boundaries are
 * resolved through the time zone rules rather than by adding 24 hours.
 *
 * A "day" runs from [dayStart] to [dayStart] the next calendar day, so with dayStart 04:00 work at
 * 02:00 belongs to the previous day. [daySplit] says how entries crossing that boundary are counted.
 */
class Periods(
    val timeZone: TimeZone,
    val firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
    val dayStart: LocalTime = LocalTime(0, 0),
    val daySplit: DaySplit = DaySplit.AtBoundary,
) {
    /** The working day [instant] belongs to. */
    fun dateOf(instant: Instant): LocalDate {
        val local = instant.toLocalDateTime(timeZone)
        return if (local.time < dayStart) local.date.minus(1, DateTimeUnit.DAY) else local.date
    }

    /** Start of the working day [date]. A [dayStart] that falls in a DST gap resolves to the next valid time. */
    fun startOf(date: LocalDate): Instant = LocalDateTime(date, dayStart).toInstant(timeZone)

    /** Local dates [from, toExclusive) as an absolute range. */
    fun dates(from: LocalDate, toExclusive: LocalDate): TimeRange =
        TimeRange(startOf(from), startOf(toExclusive))

    fun day(date: LocalDate): TimeRange = dates(date, date.plus(1, DateTimeUnit.DAY))

    fun weekStart(date: LocalDate): LocalDate {
        val offset = (date.dayOfWeek.isoDayNumber - firstDayOfWeek.isoDayNumber + 7) % 7
        return date.minus(offset, DateTimeUnit.DAY)
    }

    fun week(date: LocalDate): TimeRange {
        val start = weekStart(date)
        return dates(start, start.plus(1, DateTimeUnit.WEEK))
    }

    fun monthStart(date: LocalDate): LocalDate = LocalDate(date.year, date.month, 1)

    fun month(date: LocalDate): TimeRange {
        val start = monthStart(date)
        return dates(start, start.plus(1, DateTimeUnit.MONTH))
    }

    fun year(date: LocalDate): TimeRange =
        dates(LocalDate(date.year, 1, 1), LocalDate(date.year + 1, 1, 1))
}
