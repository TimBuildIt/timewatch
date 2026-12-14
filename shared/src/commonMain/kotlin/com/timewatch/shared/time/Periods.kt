package com.timewatch.shared.time

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/**
 * Calendar periods (day, week, month, year) expressed as absolute [TimeRange]s
 * in the user's local time zone. Handles DST because day boundaries are
 * resolved through the time zone rules rather than by adding 24 hours.
 */
class Periods(
    val timeZone: TimeZone,
    val firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
) {
    fun dateOf(instant: Instant): LocalDate = instant.toLocalDateTime(timeZone).date

    fun startOf(date: LocalDate): Instant = date.atStartOfDayIn(timeZone)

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
