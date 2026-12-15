package com.timewatch.shared.model

import com.timewatch.shared.time.TimeRange
import kotlinx.datetime.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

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
 * Worked time is the interval minus every timer pause inside it and minus [breakMinutes] typed in by hand.
 *
 * [hourlyRateCents] and [overtime] are copies of the rate taken when the rate was chosen, so later rate
 * edits don't change what past work is worth (unless the user applies them to existing entries).
 * [lockedAmountCents] is set while the entry is paid: totals use it, so paid work never changes value.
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
    val billingStatus: BillingStatus = BillingStatus.Unbilled,
    val breakMinutes: Int = 0,
    val invoiceId: String? = null,
    /** Null when the entry has no rate snapshot (no rate chosen). */
    val overtime: Overtime? = null,
    val lockedAmountCents: Long? = null,
    /** Miles driven, in tenths of a mile. */
    val mileageTenths: Int = 0,
    val mileageRateId: String? = null,
    /** Copy of the mileage rate (tenths of a cent per mile) taken when it was chosen. */
    val millsPerMile: Long? = null,
) {
    /** What the miles are worth, or null without miles or a mileage rate. */
    val mileageCents: Long? get() = mileageAmount(mileageTenths, millsPerMile)
    val isRunning: Boolean get() = end == null
    val activePause: Pause? get() = pauses.firstOrNull { it.isActive }
    val isPaused: Boolean get() = activePause != null
    val manualBreak: Duration get() = breakMinutes.minutes

    /** The entry's own span, using [now] as the end while running. */
    fun span(now: Instant): TimeRange = TimeRange(start, maxOf(start, end ?: now))

    /** Total time worked in this entry, breaks excluded. */
    fun worked(now: Instant): Duration = workedWithin(span(now), now)

    /** Total break time in this entry: timer breaks plus typed-in break time. */
    fun paused(now: Instant): Duration = pausedWithin(span(now), now) + manualBreak

    /** Elapsed time of the break currently in progress, or zero. */
    fun currentPauseElapsed(now: Instant): Duration =
        activePause?.let { now - it.start }?.coerceAtLeast(Duration.ZERO) ?: Duration.ZERO

    /**
     * Worked time that falls inside [range] — used for day/week/year totals across midnight.
     * Typed-in break time is spread evenly over the entry's span.
     */
    fun workedWithin(range: TimeRange, now: Instant): Duration {
        val span = span(now)
        val clipped = span.intersect(range) ?: return Duration.ZERO
        val manual = if (breakMinutes == 0 || span.duration == Duration.ZERO) Duration.ZERO
        else manualBreak * (clipped.duration / span.duration)
        return (clipped.duration - pausedWithin(clipped, now) - manual).coerceAtLeast(Duration.ZERO)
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

/** Tenths of a mile times tenths of a cent per mile, rounded to the cent. */
fun mileageAmount(tenths: Int, millsPerMile: Long?): Long? =
    if (tenths <= 0 || millsPerMile == null) null else (tenths * millsPerMile + 50) / 100

/** "12.5" for 125 tenths, "12" for 120. */
fun formatMiles(tenths: Int): String = if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"

fun amountFor(worked: Duration, hourlyCents: Long): Long = (worked.inWholeSeconds * hourlyCents + 1800) / 3600

/** Sum of worked time of all entries inside [range]. */
fun List<TimeEntry>.totalWorked(range: TimeRange, now: Instant): Duration =
    fold(Duration.ZERO) { total, entry -> total + entry.workedWithin(range, now) }


/** Invoicing state of an entry. Stored as [dbValue] in time_entry.billing_status. */
enum class BillingStatus(val dbValue: String, val label: String) {
    Unbilled("unbilled", "Not invoiced"),
    Invoiced("invoiced", "Invoiced"),
    Paid("paid", "Paid");

    companion object {
        fun fromDb(value: String): BillingStatus = entries.firstOrNull { it.dbValue == value } ?: Unbilled
    }
}
