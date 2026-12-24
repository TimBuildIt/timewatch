package com.timewatch.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.timewatch.shared.db.Time_entry
import com.timewatch.shared.db.Time_pause
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Overtime
import com.timewatch.shared.model.Pause
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.pay.Timesheet
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.TimeRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid

/** One field of a bulk edit: leave every entry as it is, or set them all to [value]. */
sealed interface Change<out T> {
    data object Keep : Change<Nothing>
    data class Set<T>(val value: T) : Change<T>
}

/** A bulk edit of several entries. Fields left at [Change.Keep] stay as they are on each entry. */
fun <T> Change<T>.or(current: T): T = if (this is Change.Set) value else current

data class BulkEdit(
    val clientId: Change<String?> = Change.Keep,
    val projectId: Change<String?> = Change.Keep,
    val taskId: Change<String?> = Change.Keep,
    val rateId: Change<String?> = Change.Keep,
    val status: Change<BillingStatus> = Change.Keep,
) {
    val isEmpty: Boolean get() = this == BulkEdit()
}

/** Miles on an entry: [tenths] of a mile at mileage rate [rateId]. */
data class Mileage(val tenths: Int, val rateId: String?) {
    companion object {
        val NONE = Mileage(0, null)
    }
}

/** The rate as copied onto an entry. */
internal data class RateSnapshot(val cents: Long?, val overtime: Overtime?) {
    companion object {
        val NONE = RateSnapshot(null, null)
    }
}

/**
 * All reads and writes of time entries and breaks. Every write runs in a transaction and
 * validates first, so a rejected action ([TimeTrackingException]) never leaves partial data.
 * Every write marks rows pending_sync so a future sync engine can upload them.
 *
 * [periods] is used to work out what an entry is worth when it is marked paid (overtime depends
 * on the week), so the amount can be locked.
 */
class TimeEntryRepository(
    private val db: TimewatchDatabase,
    private val clock: Clock = Clock.System,
    private val ioContext: CoroutineContext = Dispatchers.Default,
    private val newId: () -> String = { Uuid.random().toString() },
    private val periods: () -> Periods = { Periods(TimeZone.UTC) },
) {
    private val entries get() = db.timeEntryQueries
    private val pauses get() = db.timePauseQueries

    /** Entries of [accountId] that overlap [range], newest first, with their breaks. Updates live. */
    fun observeRange(accountId: String, range: TimeRange): Flow<List<TimeEntry>> {
        val start = range.start.toEpochMilliseconds()
        val end = range.end.toEpochMilliseconds()
        return combine(
            entries.selectOverlapping(accountId, end, start).asFlow().mapToList(ioContext),
            pauses.selectForRange(accountId, end, start).asFlow().mapToList(ioContext),
        ) { entryRows, pauseRows ->
            val pausesByEntry = pauseRows.map { it.toModel() }.groupBy { it.entryId }
            entryRows.map { it.toModel(pausesByEntry[it.id].orEmpty()) }
        }
    }

    suspend fun entry(id: String): TimeEntry? = withContext(ioContext) {
        entries.selectById(id).executeAsOneOrNull()?.let { it.toModel(pausesOf(it.id)) }
    }

    /** The running entry (with its breaks), updated whenever entries or breaks change; null when stopped. */
    fun observeRunning(accountId: String): Flow<TimeEntry?> =
        kotlinx.coroutines.flow.merge(
            entries.selectRunning(accountId).asFlow(),
            pauses.selectForRange(accountId, Long.MAX_VALUE, 0).asFlow(),
        ).map { running(accountId) }.distinctUntilChanged()

    suspend fun running(accountId: String): TimeEntry? = withContext(ioContext) {
        entries.selectRunning(accountId).executeAsOneOrNull()?.let { it.toModel(pausesOf(it.id)) }
    }

    /** Punch in now, or at an earlier [at] time ("Started at"). */
    suspend fun punchIn(
        accountId: String,
        at: Instant? = null,
        work: WorkSelection = WorkSelection.NONE,
    ): String = withContext(ioContext) {
        val now = clock.now()
        val start = at ?: now
        if (start > now) throw TimeTrackingException("The start time can't be in the future.")
        db.transactionWithResult {
            if (entries.selectRunning(accountId).executeAsOneOrNull() != null) {
                throw TimeTrackingException("You're already punched in.")
            }
            // Only work up to now: entries planned for later don't stop the timer.
            requireNoConflict(accountId, start, end = now, excludeId = "")
            val id = newId()
            insert(id, accountId, start, null, "", now, work, 0, Mileage.NONE)
            id
        }
    }

    /**
     * Punch out now, or at an earlier [at] time ("Stopped at"). If a break is running, the entry
     * ends when the break started and the break is dropped, so a break left running overnight
     * doesn't turn into hours of break.
     */
    suspend fun punchOut(accountId: String, at: Instant? = null) = withContext(ioContext) {
        val now = clock.now()
        val end = at ?: now
        if (end > now) throw TimeTrackingException("The end time can't be in the future.")
        db.transaction {
            val running = entries.selectRunning(accountId).executeAsOneOrNull()
                ?: throw TimeTrackingException("You're not punched in.")
            if (end.ms < running.start_at) {
                throw TimeTrackingException("The end time is before you punched in.")
            }
            val active = pauses.selectForEntry(running.id).executeAsList().filter { it.end_at == null }
            active.forEach { pauses.softDeleteById(now.ms, it.id) }
            // Never before the start, which may have been moved to after the break began.
            val endMs = (active.minOfOrNull { it.start_at } ?: end.ms).coerceAtMost(end.ms).coerceAtLeast(running.start_at)
            entries.updateEnd(endMs, now.ms, running.id)
            // An entry marked paid while it ran gets its amount locked now that it is finished.
            if (running.billing_status == BillingStatus.Paid.dbValue) applyStatus(listOf(running.id), BillingStatus.Paid, now, relock = true)
        }
    }

    /** Start a break. Break time is subtracted from worked time. */
    suspend fun startPause(accountId: String) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            val running = entries.selectRunning(accountId).executeAsOneOrNull()
                ?: throw TimeTrackingException("Punch in before starting a break.")
            if (pauses.selectForEntry(running.id).executeAsList().any { it.end_at == null }) {
                throw TimeTrackingException("A break is already running.")
            }
            pauses.insert(newId(), running.id, now.ms, now.ms, now.ms)
        }
    }

    suspend fun endPause(accountId: String) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            val running = entries.selectRunning(accountId).executeAsOneOrNull()
                ?: throw TimeTrackingException("You're not punched in.")
            val active = pauses.selectForEntry(running.id).executeAsList().firstOrNull { it.end_at == null }
                ?: throw TimeTrackingException("No break is running.")
            pauses.updateEnd(now.ms, now.ms, active.id)
        }
    }

    /** Add a completed entry after the fact. [breakMinutes] is subtracted from the worked time. */
    suspend fun addEntry(
        accountId: String,
        start: Instant,
        end: Instant,
        note: String,
        work: WorkSelection = WorkSelection.NONE,
        breakMinutes: Int = 0,
        status: BillingStatus = BillingStatus.Unbilled,
        mileage: Mileage = Mileage.NONE,
        /** Save even if it overlaps another entry (the user was warned). */
        allowOverlap: Boolean = false,
    ): String = withContext(ioContext) {
        val now = clock.now()
        validateTimes(start, end, now)
        validateBreak(start, end, breakMinutes)
        validateMileage(mileage)
        db.transactionWithResult {
            if (!allowOverlap) requireNoConflict(accountId, start, end, excludeId = "")
            val id = newId()
            insert(id, accountId, start, end, note.trim(), now, work, breakMinutes, mileage)
            if (status != BillingStatus.Unbilled) applyStatus(listOf(id), status, now)
            id
        }
    }

    /**
     * Change an entry. [end] may only be null for the entry that is currently running.
     * [breakMinutes] is the entry's whole break time; when it differs from the current total, the timer
     * breaks are replaced by this typed-in value. Null leaves the breaks alone.
     */
    suspend fun updateEntry(
        id: String,
        start: Instant,
        end: Instant?,
        note: String,
        work: WorkSelection,
        billingStatus: BillingStatus? = null,
        breakMinutes: Int? = null,
        /** Null leaves the miles as they are. */
        mileage: Mileage? = null,
        allowOverlap: Boolean = false,
    ) = withContext(ioContext) {
        val now = clock.now()
        mileage?.let(::validateMileage)
        db.transaction {
            val existing = entries.selectById(id).executeAsOneOrNull()
                ?: throw TimeTrackingException("That entry no longer exists.")
            if (end == null && existing.end_at != null) {
                throw TimeTrackingException("Please enter an end time.")
            }
            if (end != null) validateTimes(start, end, now)
            else if (start > now) throw TimeTrackingException("A running entry can't start in the future.")
            if (!allowOverlap) requireNoConflict(existing.account_id, start, end ?: now, excludeId = id)

            // Stopping it by giving it an end time drops a break that is still running, like punching out.
            if (end != null) pauses.selectForEntry(id).executeAsList().filter { it.end_at == null }.forEach { pauses.softDeleteById(now.ms, it.id) }

            var manual = existing.break_minutes.toInt()
            if (breakMinutes != null) {
                val closed = pauses.selectForEntry(id).executeAsList().filter { it.end_at != null }
                val timerMinutes = closed.sumOf { (it.end_at!! - it.start_at) / 60_000 }.toInt()
                if (breakMinutes != timerMinutes + manual) {
                    if (end != null) validateBreak(start, end, breakMinutes)
                    closed.forEach { pauses.softDeleteById(now.ms, it.id) }
                    manual = breakMinutes
                }
            }
            val miles = mileage ?: Mileage(existing.mileage_tenths.toInt(), existing.mileage_rate_id)
            // Keep the recorded rate unless a different rate was chosen.
            val snap = if (work.rateId == existing.rate_id) existing.snapshot() else snapshot(work.rateId)
            entries.updateDetails(
                start.ms, end?.ms, note.trim(), manual.toLong(),
                work.clientId, work.projectId, work.taskId, work.rateId, snap.cents,
                snap.overtime?.dailyMinutes?.toLong(), snap.overtime?.weeklyMinutes?.toLong(), snap.overtime?.percent?.toLong(),
                miles.tenths.toLong(), miles.rateId, millsOf(miles, existing),
                now.ms, id,
            )
            val status = billingStatus ?: BillingStatus.fromDb(existing.billing_status)
            // Re-lock a paid entry the user edited on purpose; otherwise just apply the status.
            applyStatus(listOf(id), status, now, relock = true)
        }
    }

    /** Change client/project/task/rate of the running entry (selectors on the Home screen). No-op when not punched in. */
    suspend fun updateRunningWork(accountId: String, work: WorkSelection) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            val running = entries.selectRunning(accountId).executeAsOneOrNull() ?: return@transaction
            val snap = if (work.rateId == running.rate_id) running.snapshot() else snapshot(work.rateId)
            entries.updateWork(
                work.clientId, work.projectId, work.taskId, work.rateId, snap.cents,
                snap.overtime?.dailyMinutes?.toLong(), snap.overtime?.weeklyMinutes?.toLong(), snap.overtime?.percent?.toLong(),
                now.ms, running.id,
            )
        }
    }

    /** Mark entries unbilled, invoiced or paid. Paid entries get their current amount locked. */
    suspend fun setBillingStatus(ids: Collection<String>, status: BillingStatus) = withContext(ioContext) {
        if (ids.isEmpty()) return@withContext
        val now = clock.now()
        db.transaction { applyStatus(ids, status, now) }
    }

    /**
     * Change several entries at once. Only the fields set in [edit] change; everything else stays as it
     * was on each entry, so entries of different clients keep their own client unless a client is chosen.
     * Choosing a client clears a project (and task) that belongs to another client.
     */
    suspend fun bulkEdit(ids: Collection<String>, edit: BulkEdit) =
        withContext(ioContext) {
            if (ids.isEmpty() || edit.isEmpty) return@withContext
            val now = clock.now()
            db.transaction {
                val rows = ids.chunked(500).flatMap { entries.selectByIds(it).executeAsList() }
                val accounts = rows.map { it.account_id }.toSet()
                val projectClient = accounts.flatMap { db.projectQueries.selectAll(it).executeAsList() }.associate { it.id to it.client_id }
                val taskProjectOf = accounts.flatMap { db.taskQueries.selectAll(it).executeAsList() }.associate { it.id to it.project_id }
                val catalogProjectClient = { id: String -> projectClient[id] }
                val taskProject = { id: String -> taskProjectOf[id] }
                rows.forEach { row ->
                    var client = edit.clientId.or(row.client_id)
                    var project = edit.projectId.or(row.project_id)
                    var task = edit.taskId.or(row.task_id)
                    if (edit.projectId is Change.Set) {
                        // A project picks its own client.
                        project?.let(catalogProjectClient)?.let { client = it }
                    } else if (project != null && edit.clientId is Change.Set && catalogProjectClient(project).let { it != null && it != client }) {
                        project = null
                    }
                    if (edit.taskId !is Change.Set && task != null && taskProject(task).let { it != null && it != project }) task = null
                    val rateId = edit.rateId.or(row.rate_id)
                    val snap = if (rateId == row.rate_id) row.snapshot() else snapshot(rateId)
                    entries.updateWork(
                        client, project, task, rateId, snap.cents,
                        snap.overtime?.dailyMinutes?.toLong(), snap.overtime?.weeklyMinutes?.toLong(), snap.overtime?.percent?.toLong(),
                        now.ms, row.id,
                    )
                }
                val status = (edit.status as? Change.Set)?.value
                if (status != null) applyStatus(ids, status, now)
            }
        }

    /** Soft delete: the row stays as a tombstone so the deletion can sync to other devices. */
    suspend fun deleteEntry(id: String) = deleteEntries(listOf(id))

    suspend fun deleteEntries(ids: Collection<String>) = withContext(ioContext) {
        val now = clock.now().ms
        db.transaction {
            ids.forEach { id ->
                pauses.softDeleteForEntry(now, id)
                entries.softDelete(now, id)
            }
        }
    }

    /**
     * The first other entry that overlaps [start]..[end] (end null = still running: up to now), or null.
     * Used to warn before saving an overlapping entry.
     */
    suspend fun findOverlap(accountId: String, start: Instant, end: Instant?, excludeId: String?): TimeEntry? = withContext(ioContext) {
        entries.selectFirstConflict(
            accountId = accountId,
            excludeId = excludeId ?: "",
            rangeEnd = (end ?: clock.now()).ms,
            rangeStart = start.ms,
        ).executeAsOneOrNull()?.let { it.toModel(pausesOf(it.id)) }
    }

    // ---- Rates applied to existing work

    /** How many unpaid entries use [rateId] (what "apply to existing entries" would change). */
    suspend fun unpaidCountForRate(rateId: String): Long = withContext(ioContext) {
        entries.countForRate(rateId).executeAsOne()
    }

    /** How many unpaid entries use mileage rate [rateId]. */
    suspend fun unpaidCountForMileageRate(rateId: String): Long = withContext(ioContext) {
        entries.countForMileageRate(rateId).executeAsOne()
    }

    // ---- Used inside other repositories' transactions

    /** Sets [status] on [ids]. Paid locks the current amount; anything else unlocks it. */
    internal fun applyStatus(ids: Collection<String>, status: BillingStatus, now: Instant, relock: Boolean = false) {
        if (ids.isEmpty()) return
        val rows = ids.chunked(500).flatMap { entries.selectByIds(it).executeAsList() }
        ids.chunked(500).forEach { entries.updateBillingStatus(status.dbValue, now.ms, it) }
        if (status == BillingStatus.Paid) {
            val toLock = rows.filter { relock || it.billing_status != BillingStatus.Paid.dbValue || it.locked_amount_cents == null }
            lockAmounts(toLock.map { it.id }, now)
        } else {
            rows.filter { it.locked_amount_cents != null }.forEach { entries.updateLockedAmount(null, now.ms, it.id) }
        }
    }

    /** Works out what each entry is worth right now (with overtime) and stores it as its locked amount. */
    private fun lockAmounts(ids: List<String>, now: Instant) {
        if (ids.isEmpty()) return
        val rows = ids.chunked(500).flatMap { entries.selectByIds(it).executeAsList() }
        val periods = periods()
        rows.groupBy { it.account_id }.forEach { (account, list) ->
            val from = periods.startOf(periods.weekStart(periods.dateOf(Instant.fromEpochMilliseconds(list.minOf { it.start_at }))))
            val last = Instant.fromEpochMilliseconds(list.maxOf { it.end_at ?: now.ms })
            val to = periods.startOf(periods.dateOf(last).plus(1, DateTimeUnit.DAY))
            val targets = list.map { it.id }.toSet()
            val around = entries.selectOverlapping(account, to.ms, from.ms).executeAsList()
            val pausesByEntry = pauses.selectForRange(account, to.ms, from.ms).executeAsList().map { it.toModel() }.groupBy { it.entryId }
            val models = around.map { row ->
                row.toModel(pausesByEntry[row.id].orEmpty()).let { if (it.id in targets) it.copy(lockedAmountCents = null) else it }
            }
            val sheet = Timesheet(models, periods, now)
            // A running entry isn't finished: it is locked when it stops.
            list.forEach { entries.updateLockedAmount(if (it.end_at == null) null else sheet.entryAmount(it.id), now.ms, it.id) }
        }
    }

    internal fun snapshot(rateId: String?): RateSnapshot {
        val rate = rateId?.let { db.rateQueries.selectById(it).executeAsOneOrNull() } ?: return RateSnapshot.NONE
        return RateSnapshot(
            rate.hourly_cents,
            Overtime(rate.overtime_daily_minutes?.toInt(), rate.overtime_weekly_minutes?.toInt(), rate.overtime_percent.toInt()),
        )
    }

    private fun insert(id: String, accountId: String, start: Instant, end: Instant?, note: String, now: Instant, work: WorkSelection, breakMinutes: Int, mileage: Mileage) {
        val snap = snapshot(work.rateId)
        entries.insert(
            id, accountId, start.ms, end?.ms, note, now.ms, now.ms,
            work.clientId, work.projectId, work.taskId, work.rateId, snap.cents,
            snap.overtime?.dailyMinutes?.toLong(), snap.overtime?.weeklyMinutes?.toLong(), snap.overtime?.percent?.toLong(),
            breakMinutes.toLong(),
            mileage.tenths.toLong(), mileage.rateId, millsOf(mileage, null),
        )
    }

    /** The entry's copy of the mileage rate: kept when the rate didn't change, else the rate's current value. */
    private fun millsOf(mileage: Mileage, existing: Time_entry?): Long? {
        if (mileage.rateId == null) return null
        if (existing != null && existing.mileage_rate_id == mileage.rateId && existing.mills_per_mile != null) return existing.mills_per_mile
        return db.mileageRateQueries.selectById(mileage.rateId).executeAsOneOrNull()?.mills_per_mile
    }

    private fun validateMileage(mileage: Mileage) {
        if (mileage.tenths < 0) throw TimeTrackingException("Miles can't be negative.")
    }

    /** Entries may be in the future (planned work); only the order of start and end is checked. */
    @Suppress("UNUSED_PARAMETER")
    private fun validateTimes(start: Instant, end: Instant, now: Instant) {
        if (end < start) throw TimeTrackingException("The end time is before the start time.")
    }

    private fun validateBreak(start: Instant, end: Instant, breakMinutes: Int) {
        if (breakMinutes < 0) throw TimeTrackingException("A break can't be negative.")
        if (breakMinutes > (end - start).inWholeMinutes) throw TimeTrackingException("The break is longer than the entry.")
    }

    private fun requireNoConflict(accountId: String, start: Instant, end: Instant, excludeId: String) {
        val conflict = entries.selectFirstConflict(
            accountId = accountId,
            excludeId = excludeId,
            rangeEnd = end.ms,
            rangeStart = start.ms,
        ).executeAsOneOrNull() ?: return
        throw TimeTrackingException(
            if (conflict.end_at == null) "That overlaps the entry that is still running."
            else "That overlaps another entry."
        )
    }

    private fun pausesOf(entryId: String): List<Pause> =
        pauses.selectForEntry(entryId).executeAsList().map { it.toModel() }
}

internal val Instant.ms: Long get() = toEpochMilliseconds()

internal fun Time_entry.snapshot() = RateSnapshot(
    hourly_rate_cents,
    overtime_percent?.let { Overtime(overtime_daily_minutes?.toInt(), overtime_weekly_minutes?.toInt(), it.toInt()) },
)

internal fun Time_entry.toModel(pauses: List<Pause>) = TimeEntry(
    id = id,
    accountId = account_id,
    start = Instant.fromEpochMilliseconds(start_at),
    end = end_at?.let(Instant::fromEpochMilliseconds),
    note = note,
    pauses = pauses,
    work = WorkSelection(client_id, project_id, task_id, rate_id),
    hourlyRateCents = hourly_rate_cents,
    billingStatus = BillingStatus.fromDb(billing_status),
    breakMinutes = break_minutes.toInt(),
    invoiceId = invoice_id,
    overtime = snapshot().overtime,
    lockedAmountCents = locked_amount_cents,
    mileageTenths = mileage_tenths.toInt(),
    mileageRateId = mileage_rate_id,
    millsPerMile = mills_per_mile,
)

internal fun Time_pause.toModel() = Pause(
    id = id,
    entryId = entry_id,
    start = Instant.fromEpochMilliseconds(start_at),
    end = end_at?.let(Instant::fromEpochMilliseconds),
)
