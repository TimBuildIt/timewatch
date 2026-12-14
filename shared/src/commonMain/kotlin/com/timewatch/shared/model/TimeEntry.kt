package com.timewatch.shared.model

import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.TimeRange
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.time.Duration

/** A break inside a [TimeEntry]. [end] is null while the break is in progress. */
data class Pause(
    val id: String,
    val entryId: String,
    val start: Instant,
    val end: Instant?,
) {
    val isActive: Boolean get() = end == null
}

/**
 * One worked interval. [end] is null while the user is punched in.
 * Worked time is the interval minus every pause that falls inside it.
 * [hourlyRateCents] is the rate captured when the rate was chosen, so later rate edits
 * don't change what past work is worth.
 */
data class TimeEntry(
    val id: String,
    val accountId: String,
    val start: Instant,
    val end: Instant?,
    val note: String,
    val pauses: List<Pause>,
    val work: WorkSelection = WorkSelection.NONE,
    val hourlyRateCents: Long? = null,
) {
    val isRunning: Boolean get() = end == null
    val activePause: Pause? get() = pauses.firstOrNull { it.isActive }
    val isPaused: Boolean get() = activePause != null

    /** The entry's own span, using [now] as the end while running. */
    fun span(now: Instant): TimeRange = TimeRange(start, maxOf(start, end ?: now))

    /** Total time worked in this entry, breaks excluded. */
    fun worked(now: Instant): Duration = workedWithin(span(now), now)

    /** Total break time in this entry. */
    fun paused(now: Instant): Duration = pausedWithin(span(now), now)

    /** Elapsed time of the break currently in progress, or zero. */
    fun currentPauseElapsed(now: Instant): Duration =
        activePause?.let { now - it.start }?.coerceAtLeast(Duration.ZERO) ?: Duration.ZERO

    /** Worked time that falls inside [range] — used for day/week/year totals across midnight. */
    fun workedWithin(range: TimeRange, now: Instant): Duration {
        val clipped = span(now).intersect(range) ?: return Duration.ZERO
        return (clipped.duration - pausedWithin(clipped, now)).coerceAtLeast(Duration.ZERO)
    }

    /** Billable amount for the work inside [range], rounded to the cent, or null without a rate. */
    fun amountWithin(range: TimeRange, now: Instant): Long? =
        hourlyRateCents?.let { amountFor(workedWithin(range, now), it) }

    private fun pausedWithin(range: TimeRange, now: Instant): Duration =
        pauses.fold(Duration.ZERO) { total, pause ->
            val pauseEnd = maxOf(pause.start, pause.end ?: now)
            val clipped = TimeRange(pause.start, pauseEnd).intersect(range)
            total + (clipped?.duration ?: Duration.ZERO)
        }
}

fun amountFor(worked: Duration, hourlyCents: Long): Long = (worked.inWholeSeconds * hourlyCents + 1800) / 3600

/** Sum of worked time of all entries inside [range]. */
fun List<TimeEntry>.totalWorked(range: TimeRange, now: Instant): Duration =
    fold(Duration.ZERO) { total, entry -> total + entry.workedWithin(range, now) }

/** Sum of billable amounts inside [range]; null when none of the entries has a rate. */
fun List<TimeEntry>.totalAmount(range: TimeRange, now: Instant): Long? =
    mapNotNull { it.amountWithin(range, now) }.takeIf { it.isNotEmpty() }?.sum()

/** Worked time per local date. Runs in O(entries × days spanned), not O(entries × days in range). */
fun List<TimeEntry>.dailyTotals(periods: Periods, now: Instant): Map<LocalDate, Duration> {
    val totals = HashMap<LocalDate, Duration>()
    for (entry in this) {
        var day = periods.dateOf(entry.start)
        val last = periods.dateOf(entry.end ?: now)
        while (day <= last) {
            val worked = entry.workedWithin(periods.day(day), now)
            if (worked > Duration.ZERO) totals[day] = (totals[day] ?: Duration.ZERO) + worked
            day = day.plus(1, DateTimeUnit.DAY)
        }
    }
    return totals
}
