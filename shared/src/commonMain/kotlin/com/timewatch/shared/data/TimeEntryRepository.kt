package com.timewatch.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.timewatch.shared.db.Time_entry
import com.timewatch.shared.db.Time_pause
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Pause
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.time.TimeRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid

/**
 * All reads and writes of time entries and breaks. Every write runs in a transaction and
 * validates first, so a rejected action ([TimeTrackingException]) never leaves partial data.
 * Every write marks rows pending_sync so a future sync engine can upload them.
 */
class TimeEntryRepository(
    private val db: TimewatchDatabase,
    private val clock: Clock = Clock.System,
    private val ioContext: CoroutineContext = Dispatchers.Default,
    private val newId: () -> String = { Uuid.random().toString() },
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
            requireNoConflict(accountId, start, end = null, excludeId = "")
            val id = newId()
            entries.insert(id, accountId, start.ms, null, "", now.ms, now.ms, work.clientId, work.projectId, work.taskId, work.rateId, rateCents(work.rateId))
            id
        }
    }

    /** Punch out now, or at an earlier [at] time ("Stopped at"). Ends a running break too. */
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
            pauses.selectForEntry(running.id).executeAsList()
                .filter { it.end_at == null }
                .forEach { pauses.updateEnd(maxOf(it.start_at, end.ms), now.ms, it.id) }
            entries.updateEnd(end.ms, now.ms, running.id)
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

    /** Add a completed entry after the fact. */
    suspend fun addEntry(accountId: String, start: Instant, end: Instant, note: String, work: WorkSelection = WorkSelection.NONE): String =
        withContext(ioContext) {
            val now = clock.now()
            validateTimes(start, end, now)
            db.transactionWithResult {
                requireNoConflict(accountId, start, end, excludeId = "")
                val id = newId()
                entries.insert(id, accountId, start.ms, end.ms, note.trim(), now.ms, now.ms, work.clientId, work.projectId, work.taskId, work.rateId, rateCents(work.rateId))
                id
            }
        }

    /** Change times or note. [end] may only be null for the entry that is currently running. */
    suspend fun updateEntry(
        id: String,
        start: Instant,
        end: Instant?,
        note: String,
        work: WorkSelection,
        billingStatus: BillingStatus? = null,
    ) =
        withContext(ioContext) {
            val now = clock.now()
            db.transaction {
                val existing = entries.selectById(id).executeAsOneOrNull()
                    ?: throw TimeTrackingException("That entry no longer exists.")
                if (end == null && existing.end_at != null) {
                    throw TimeTrackingException("Please enter an end time.")
                }
                if (end != null) validateTimes(start, end, now)
                else if (start > now) throw TimeTrackingException("The start time can't be in the future.")
                requireNoConflict(existing.account_id, start, end, excludeId = id)
                // Keep the recorded rate amount unless a different rate was chosen.
                val cents = if (work.rateId == existing.rate_id) existing.hourly_rate_cents else rateCents(work.rateId)
                entries.updateDetails(start.ms, end?.ms, note.trim(), work.clientId, work.projectId, work.taskId, work.rateId, cents, now.ms, id)
                if (billingStatus != null) entries.updateBillingStatus(billingStatus.dbValue, now.ms, listOf(id))
            }
        }

    /** Change client/project/task/rate of the running entry (selectors on the Home screen). No-op when not punched in. */
    suspend fun updateRunningWork(accountId: String, work: WorkSelection) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            val running = entries.selectRunning(accountId).executeAsOneOrNull() ?: return@transaction
            val cents = if (work.rateId == running.rate_id) running.hourly_rate_cents else rateCents(work.rateId)
            entries.updateWork(work.clientId, work.projectId, work.taskId, work.rateId, cents, now.ms, running.id)
        }
    }

    /** Mark entries unbilled, invoiced or paid (e.g. everything on an exported invoice). */
    suspend fun setBillingStatus(ids: Collection<String>, status: BillingStatus) = withContext(ioContext) {
        if (ids.isEmpty()) return@withContext
        val now = clock.now().ms
        db.transaction { ids.chunked(500).forEach { entries.updateBillingStatus(status.dbValue, now, it) } }
    }

    /** Soft delete: the row stays as a tombstone so the deletion can sync to other devices. */
    suspend fun deleteEntry(id: String) = withContext(ioContext) {
        val now = clock.now().ms
        db.transaction {
            pauses.softDeleteForEntry(now, id)
            entries.softDelete(now, id)
        }
    }

    private fun validateTimes(start: Instant, end: Instant, now: Instant) {
        if (end < start) throw TimeTrackingException("The end time is before the start time.")
        if (end > now) throw TimeTrackingException("Times can't be in the future.")
    }

    private fun requireNoConflict(accountId: String, start: Instant, end: Instant?, excludeId: String) {
        val conflict = entries.selectFirstConflict(
            accountId = accountId,
            excludeId = excludeId,
            rangeEnd = end?.ms ?: Long.MAX_VALUE,
            rangeStart = start.ms,
        ).executeAsOneOrNull() ?: return
        throw TimeTrackingException(
            if (conflict.end_at == null) "That overlaps the entry that is still running."
            else "That overlaps another entry."
        )
    }

    private fun rateCents(rateId: String?): Long? =
        rateId?.let { db.rateQueries.selectById(it).executeAsOneOrNull()?.hourly_cents }

    private fun pausesOf(entryId: String): List<Pause> =
        pauses.selectForEntry(entryId).executeAsList().map { it.toModel() }
}

private val Instant.ms: Long get() = toEpochMilliseconds()

private fun Time_entry.toModel(pauses: List<Pause>) = TimeEntry(
    id = id,
    accountId = account_id,
    start = Instant.fromEpochMilliseconds(start_at),
    end = end_at?.let(Instant::fromEpochMilliseconds),
    note = note,
    pauses = pauses,
    work = WorkSelection(client_id, project_id, task_id, rate_id),
    hourlyRateCents = hourly_rate_cents,
    billingStatus = BillingStatus.fromDb(billing_status),
)

private fun Time_pause.toModel() = Pause(
    id = id,
    entryId = entry_id,
    start = Instant.fromEpochMilliseconds(start_at),
    end = end_at?.let(Instant::fromEpochMilliseconds),
)
