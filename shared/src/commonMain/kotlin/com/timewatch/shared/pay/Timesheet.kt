package com.timewatch.shared.pay

import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Rate
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.time.DaySplit
import com.timewatch.shared.time.Periods
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Worked time of one entry on one working day, with the part that is overtime and what it is worth. */
data class WorkPiece(
    val entry: TimeEntry,
    val date: LocalDate,
    val worked: Duration,
    val overtime: Duration,
    /** Null when the entry has no rate. */
    val amountCents: Long?,
    /** What the overtime part is worth at the overtime rate (part of [amountCents]); null when the entry has no rate. */
    val overtimeCents: Long? = null,
)

/** A day's (or any period's) worked time and money, with the worked time split by billing status. */
data class DayTotals(
    val worked: Duration = Duration.ZERO,
    /** Null when none of the work has a rate. */
    val amountCents: Long? = null,
    val unbilled: Duration = Duration.ZERO,
    val invoiced: Duration = Duration.ZERO,
    val paid: Duration = Duration.ZERO,
    /** The overtime part of [paid]. */
    val paidOvertime: Duration = Duration.ZERO,
) {
    operator fun plus(p: WorkPiece): DayTotals {
        val s = p.entry.billingStatus
        return copy(
            worked = worked + p.worked,
            amountCents = if (p.amountCents == null) amountCents else (amountCents ?: 0) + p.amountCents,
            unbilled = if (s == BillingStatus.Unbilled) unbilled + p.worked else unbilled,
            invoiced = if (s == BillingStatus.Invoiced) invoiced + p.worked else invoiced,
            paid = if (s == BillingStatus.Paid) paid + p.worked else paid,
            paidOvertime = if (s == BillingStatus.Paid) paidOvertime + p.overtime else paidOvertime,
        )
    }
}

/** One client's worked time and money (0 when the work has no rate). */
data class ClientTotals(val worked: Duration = Duration.ZERO, val amountCents: Long = 0) {
    operator fun plus(p: WorkPiece) = ClientTotals(worked + p.worked, amountCents + (p.amountCents ?: 0))
}

/**
 * The single place that turns entries into per-day worked time and money:
 *  - splits entries into working days following [Periods.dayStart] and [Periods.daySplit];
 *  - applies each entry's copy of its rate's [com.timewatch.shared.model.Overtime] rule, counting
 *    time on that rate per day and per week in chronological order;
 *  - prices regular time at the entry's recorded rate and overtime at the rule's percentage;
 *  - adds the entry's mileage to its first day;
 *  - paid entries with a locked amount always show that amount.
 *
 * Weekly overtime depends on earlier days of the week, so pass every entry from the start of the
 * week of the earliest date you will ask about. Filtering (by client etc.) is done when asking,
 * not by leaving entries out, so overtime is still counted correctly.
 */
class Timesheet(
    entries: List<TimeEntry>,
    val periods: Periods,
    val now: Instant,
    rateOf: (String?) -> Rate? = { null },
) {
    val pieces: List<WorkPiece>
    private val byEntry: Map<String, List<WorkPiece>>

    init {
        val dayUsed = HashMap<Pair<String, LocalDate>, Duration>()
        val weekUsed = HashMap<Pair<String, LocalDate>, Duration>()
        val computed = entries.sortedBy { it.start }.flatMap { entry ->
            // The entry's own copy of the overtime rule; only entries without one fall back to the rate.
            val rule = (entry.overtime ?: rateOf(entry.work.rateId)?.overtime)?.takeIf { it.isConfigured }
            val counter = entry.work.rateId ?: entry.id
            split(entry).map { (date, worked) ->
                var overtime = Duration.ZERO
                if (rule != null) {
                    val dayKey = counter to date
                    val weekKey = counter to periods.weekStart(date)
                    val dayBefore = dayUsed[dayKey] ?: Duration.ZERO
                    val weekBefore = weekUsed[weekKey] ?: Duration.ZERO
                    val dayRoom = rule.dailyMinutes?.let { (it.minutes - dayBefore).coerceAtLeast(Duration.ZERO) } ?: Duration.INFINITE
                    val weekRoom = rule.weeklyMinutes?.let { (it.minutes - weekBefore).coerceAtLeast(Duration.ZERO) } ?: Duration.INFINITE
                    overtime = worked - minOf(worked, dayRoom, weekRoom)
                    dayUsed[dayKey] = dayBefore + worked
                    weekUsed[weekKey] = weekBefore + worked
                }
                val percent = rule?.percent ?: 100
                val amount = entry.hourlyRateCents?.let { cents -> price(worked - overtime, overtime, cents, percent) }
                val overtimeAmount = entry.hourlyRateCents?.let { cents -> price(Duration.ZERO, overtime, cents, percent) }
                WorkPiece(entry, date, worked, overtime, amount, overtimeAmount)
            }.let { list ->
                // Miles are billed once, on the entry's first day.
                val miles = entry.mileageCents ?: return@let list
                list.mapIndexed { i, p -> if (i == 0) p.copy(amountCents = (p.amountCents ?: 0) + miles) else p }
            }
        }
        // Paid entries keep the amount they were paid at, shared over their days by worked time.
        pieces = computed.groupBy { it.entry.id }.values.flatMap { list ->
            val locked = list.first().entry.lockedAmountCents ?: return@flatMap list
            val total = list.fold(Duration.ZERO) { t, p -> t + p.worked }
            var left = locked
            list.mapIndexed { i, p ->
                val share = if (i == list.lastIndex) left
                else if (total == Duration.ZERO) 0L
                else (locked * p.worked.inWholeSeconds) / total.inWholeSeconds.coerceAtLeast(1)
                left -= share
                p.copy(amountCents = share)
            }
        }.sortedBy { it.entry.start }
        byEntry = pieces.groupBy { it.entry.id }
    }

    /** (working day, worked time) pieces of one entry. Always includes its start day, so every entry appears somewhere. */
    private fun split(entry: TimeEntry): List<Pair<LocalDate, Duration>> {
        val first = periods.dateOf(entry.start)
        if (periods.daySplit == DaySplit.StartDay) return listOf(first to entry.worked(now))
        val last = periods.dateOf(entry.end ?: now)
        val out = ArrayList<Pair<LocalDate, Duration>>()
        var day = first
        while (day <= last) {
            val worked = entry.workedWithin(periods.day(day), now)
            if (worked > Duration.ZERO || day == first) out += day to worked
            day = day.plus(1, DateTimeUnit.DAY)
        }
        return out
    }

    private fun piecesIn(from: LocalDate, toExclusive: LocalDate, filter: (TimeEntry) -> Boolean) =
        pieces.asSequence().filter { it.date >= from && it.date < toExclusive && filter(it.entry) }

    fun worked(from: LocalDate, toExclusive: LocalDate, filter: (TimeEntry) -> Boolean = { true }): Duration =
        piecesIn(from, toExclusive, filter).fold(Duration.ZERO) { t, p -> t + p.worked }

    fun overtime(from: LocalDate, toExclusive: LocalDate, filter: (TimeEntry) -> Boolean = { true }): Duration =
        piecesIn(from, toExclusive, filter).fold(Duration.ZERO) { t, p -> t + p.overtime }

    /** What the overtime in the range is worth at the overtime rate (0 when there is none). */
    fun overtimeCents(from: LocalDate, toExclusive: LocalDate, filter: (TimeEntry) -> Boolean = { true }): Long =
        piecesIn(from, toExclusive, filter).sumOf { it.overtimeCents ?: 0L }

    /** Null when none of the matching work has a rate. */
    fun amount(from: LocalDate, toExclusive: LocalDate, filter: (TimeEntry) -> Boolean = { true }): Long? =
        piecesIn(from, toExclusive, filter).mapNotNull { it.amountCents }.toList().takeIf { it.isNotEmpty() }?.sum()

    /** Entries with work on a day in [from, toExclusive), in start order. */
    fun entries(from: LocalDate, toExclusive: LocalDate, filter: (TimeEntry) -> Boolean = { true }): List<TimeEntry> =
        piecesIn(from, toExclusive, filter).map { it.entry }.distinctBy { it.id }.toList()

    /** Worked time per working day. */
    fun daily(filter: (TimeEntry) -> Boolean = { true }): Map<LocalDate, Duration> {
        val totals = HashMap<LocalDate, Duration>()
        pieces.forEach { p -> if (filter(p.entry)) totals[p.date] = (totals[p.date] ?: Duration.ZERO) + p.worked }
        return totals
    }

    /** Totals per working day. */
    fun dayTotals(filter: (TimeEntry) -> Boolean = { true }): Map<LocalDate, DayTotals> {
        val totals = HashMap<LocalDate, DayTotals>()
        pieces.forEach { p -> if (filter(p.entry)) totals[p.date] = (totals[p.date] ?: DayTotals()) + p }
        return totals
    }

    /** Worked time and money per client (null = no client) in [from, toExclusive). */
    fun clientTotals(from: LocalDate, toExclusive: LocalDate, filter: (TimeEntry) -> Boolean = { true }): Map<String?, ClientTotals> {
        val totals = LinkedHashMap<String?, ClientTotals>()
        piecesIn(from, toExclusive, filter).forEach { p -> totals[p.entry.work.clientId] = (totals[p.entry.work.clientId] ?: ClientTotals()) + p }
        return totals
    }

    /** [clientTotals] for every working day. */
    fun dayClientTotals(filter: (TimeEntry) -> Boolean = { true }): Map<LocalDate, Map<String?, ClientTotals>> {
        val totals = HashMap<LocalDate, HashMap<String?, ClientTotals>>()
        pieces.forEach { p ->
            if (!filter(p.entry)) return@forEach
            val day = totals.getOrPut(p.date) { HashMap() }
            day[p.entry.work.clientId] = (day[p.entry.work.clientId] ?: ClientTotals()) + p
        }
        return totals
    }

    /** Totals of [from, toExclusive). */
    fun totals(from: LocalDate, toExclusive: LocalDate, filter: (TimeEntry) -> Boolean = { true }): DayTotals =
        piecesIn(from, toExclusive, filter).fold(DayTotals()) { t, p -> t + p }

    fun piecesOf(entryId: String, from: LocalDate? = null, toExclusive: LocalDate? = null): List<WorkPiece> =
        byEntry[entryId].orEmpty().filter { (from == null || it.date >= from) && (toExclusive == null || it.date < toExclusive) }

    /** Totals of one entry, optionally only the days in [from, toExclusive). */
    fun entryWorked(entryId: String, from: LocalDate? = null, toExclusive: LocalDate? = null): Duration =
        piecesOf(entryId, from, toExclusive).fold(Duration.ZERO) { t, p -> t + p.worked }

    fun entryOvertime(entryId: String, from: LocalDate? = null, toExclusive: LocalDate? = null): Duration =
        piecesOf(entryId, from, toExclusive).fold(Duration.ZERO) { t, p -> t + p.overtime }

    fun entryAmount(entryId: String, from: LocalDate? = null, toExclusive: LocalDate? = null): Long? =
        piecesOf(entryId, from, toExclusive).mapNotNull { it.amountCents }.takeIf { it.isNotEmpty() }?.sum()

    companion object {
        /** Regular time at [hourlyCents], overtime at [percent]% of it, rounded once to the cent. */
        fun price(regular: Duration, overtime: Duration, hourlyCents: Long, percent: Int): Long {
            val centSeconds = regular.inWholeSeconds * hourlyCents * 100 + overtime.inWholeSeconds * hourlyCents * percent
            return (centSeconds + 180_000) / 360_000
        }
    }
}
