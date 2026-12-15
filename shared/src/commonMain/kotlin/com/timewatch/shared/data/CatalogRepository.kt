package com.timewatch.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.Client
import com.timewatch.shared.model.ContactInfo
import com.timewatch.shared.model.MileageRate
import com.timewatch.shared.model.Overtime
import com.timewatch.shared.model.Project
import com.timewatch.shared.model.Rate
import com.timewatch.shared.model.Task
import com.timewatch.shared.model.TaxRate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid

/** A client's own rate as edited on the client. [hourlyCents] null removes it. */
data class ClientRateEdit(
    val hourlyCents: Long?,
    val overtime: Overtime = Overtime.NONE,
    /** Picked by default for this client's work. */
    val useByDefault: Boolean = false,
    /** Also copy a changed amount onto existing unpaid entries with this rate. */
    val applyToExisting: Boolean = false,
)

/**
 * Clients, projects, tasks and rates. Adding a name that already exists (ignoring case) returns
 * the existing item instead of creating a duplicate. Deletes are soft so history keeps its names.
 */
class CatalogRepository(
    private val db: TimewatchDatabase,
    private val clock: Clock = Clock.System,
    private val ioContext: CoroutineContext = Dispatchers.Default,
    private val newId: () -> String = { Uuid.random().toString() },
) {
    fun observe(accountId: String): Flow<Catalog> = combine(
        observeMain(accountId),
        db.taxRateQueries.selectAll(accountId).asFlow().mapToList(ioContext),
    ) { catalog, taxes ->
        catalog.copy(taxRates = taxes.map { TaxRate(it.id, it.name, it.percent_thousandths, it.deleted_at != null) })
    }

    private fun observeMain(accountId: String): Flow<Catalog> = combine(
        db.clientQueries.selectAll(accountId).asFlow().mapToList(ioContext),
        db.projectQueries.selectAll(accountId).asFlow().mapToList(ioContext),
        db.taskQueries.selectAll(accountId).asFlow().mapToList(ioContext),
        db.rateQueries.selectAll(accountId).asFlow().mapToList(ioContext),
        db.mileageRateQueries.selectAll(accountId).asFlow().mapToList(ioContext),
    ) { clients, projects, tasks, rates, mileage ->
        Catalog(
            clients = clients.map {
                Client(it.id, it.name, it.default_rate_id, it.deleted_at != null, ContactInfo(it.address, it.phone, it.email, it.notes))
            },
            projects = projects.map { Project(it.id, it.client_id, it.name, it.default_rate_id, it.deleted_at != null) },
            tasks = tasks.map { Task(it.id, it.project_id, it.name, it.deleted_at != null) },
            rates = rates.map {
                Rate(
                    it.id, it.name, it.hourly_cents, it.deleted_at != null,
                    Overtime(it.overtime_daily_minutes?.toInt(), it.overtime_weekly_minutes?.toInt(), it.overtime_percent.toInt()),
                    clientId = it.client_id,
                )
            },
            mileageRates = mileage.map { MileageRate(it.id, it.name, it.mills_per_mile, it.deleted_at != null) },
        )
    }

    // ---- Clients

    suspend fun addClient(accountId: String, name: String, defaultRateId: String? = null): String = write {
        val clean = requireName(name)
        db.clientQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.name.equals(clean, ignoreCase = true) }
            ?.let { return@write it.id }
        newId().also { db.clientQueries.insert(it, accountId, clean, defaultRateId, now(), now()) }
    }

    /**
     * Saves the client. With [clientRate] its own rate is also added, changed or removed; when that rate is used
     * by default it becomes the client's default rate instead of [defaultRateId].
     */
    suspend fun updateClient(
        accountId: String, id: String, name: String, defaultRateId: String?, contact: ContactInfo? = null, clientRate: ClientRateEdit? = null,
    ) = write {
        val clean = requireName(name)
        if (db.clientQueries.selectAll(accountId).executeAsList()
                .any { it.id != id && it.deleted_at == null && it.name.equals(clean, ignoreCase = true) }
        ) throw TimeTrackingException("A client named \"$clean\" already exists.")
        var defaultRate = defaultRateId
        clientRate?.let { edit ->
            val now = now()
            val existing = db.rateQueries.selectAll(accountId).executeAsList().firstOrNull { it.client_id == id && it.deleted_at == null }
            val o = edit.overtime
            val rateId = when {
                edit.hourlyCents == null -> { existing?.let { db.rateQueries.softDelete(now, it.id) }; null }
                existing != null -> {
                    requireAmount(edit.hourlyCents); requireOvertime(o)
                    db.rateQueries.update(existing.name, edit.hourlyCents, o.dailyMinutes?.toLong(), o.weeklyMinutes?.toLong(), o.percent.toLong(), now, existing.id)
                    if (edit.applyToExisting) {
                        db.timeEntryQueries.applyRate(edit.hourlyCents, o.dailyMinutes?.toLong(), o.weeklyMinutes?.toLong(), o.percent.toLong(), now, existing.id)
                    }
                    existing.id
                }
                else -> {
                    requireAmount(edit.hourlyCents); requireOvertime(o)
                    newId().also {
                        db.rateQueries.insertForClient(
                            it, accountId, id, edit.hourlyCents, o.dailyMinutes?.toLong(), o.weeklyMinutes?.toLong(), o.percent.toLong(), now, now,
                        )
                    }
                }
            }
            if (edit.useByDefault && rateId != null) defaultRate = rateId
            else if (defaultRate != null && defaultRate == existing?.id) defaultRate = null
        }
        db.clientQueries.update(clean, defaultRate, now(), id)
        contact?.let { c -> db.clientQueries.updateContact(c.address.trim(), c.phone.trim(), c.email.trim(), c.notes.trim(), now(), id) }
    }

    /** Also removes the client's projects and their tasks from the pickers. Existing entries keep their history. */
    suspend fun deleteClient(accountId: String, id: String) = write {
        val now = now()
        db.projectQueries.selectAll(accountId).executeAsList()
            .filter { it.client_id == id && it.deleted_at == null }
            .forEach { db.taskQueries.softDeleteForProject(now, it.id) }
        db.projectQueries.softDeleteForClient(now, id)
        db.clientQueries.softDelete(now, id)
    }

    // ---- Projects

    suspend fun addProject(accountId: String, name: String, clientId: String?, defaultRateId: String? = null): String = write {
        val clean = requireName(name)
        db.projectQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.client_id == clientId && it.name.equals(clean, ignoreCase = true) }
            ?.let { return@write it.id }
        newId().also { db.projectQueries.insert(it, accountId, clientId, clean, defaultRateId, now(), now()) }
    }

    suspend fun updateProject(accountId: String, id: String, name: String, clientId: String?, defaultRateId: String?) = write {
        val clean = requireName(name)
        if (db.projectQueries.selectAll(accountId).executeAsList().any {
                it.id != id && it.deleted_at == null && it.client_id == clientId && it.name.equals(clean, ignoreCase = true)
            }
        ) throw TimeTrackingException("That client already has a project named \"$clean\".")
        db.projectQueries.update(clientId, clean, defaultRateId, now(), id)
    }

    /** Also removes the project's tasks from the pickers. */
    suspend fun deleteProject(id: String) = write {
        val now = now()
        db.taskQueries.softDeleteForProject(now, id)
        db.projectQueries.softDelete(now, id)
    }

    // ---- Tasks

    /** Tasks belong to a project; the same name may exist in different projects. */
    suspend fun addTask(accountId: String, name: String, projectId: String?): String = write {
        val clean = requireName(name)
        db.taskQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.project_id == projectId && it.name.equals(clean, ignoreCase = true) }
            ?.let { return@write it.id }
        newId().also { db.taskQueries.insert(it, accountId, clean, projectId, now(), now()) }
    }

    suspend fun updateTask(accountId: String, id: String, name: String, projectId: String?) = write {
        val clean = requireName(name)
        if (db.taskQueries.selectAll(accountId).executeAsList().any {
                it.id != id && it.deleted_at == null && it.project_id == projectId && it.name.equals(clean, ignoreCase = true)
            }
        ) throw TimeTrackingException("That project already has a task named \"$clean\".")
        db.taskQueries.update(clean, projectId, now(), id)
    }

    suspend fun deleteTask(id: String) = write { db.taskQueries.softDelete(now(), id) }

    // ---- Rates

    suspend fun addRate(accountId: String, name: String, hourlyCents: Long, overtime: Overtime = Overtime.NONE): String = write {
        requireAmount(hourlyCents)
        requireOvertime(overtime)
        val clean = name.trim()
        db.rateQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.client_id == null && it.hourly_cents == hourlyCents && it.name.equals(clean, ignoreCase = true) }
            ?.let { return@write it.id }
        newId().also {
            db.rateQueries.insert(
                it, accountId, clean, hourlyCents,
                overtime.dailyMinutes?.toLong(), overtime.weeklyMinutes?.toLong(), overtime.percent.toLong(), now(), now(),
            )
        }
    }

    /**
     * Changing a rate's amount or overtime affects new work only: entries keep the copy of the rate they
     * were recorded with. With [applyToExisting] the change is also copied onto existing entries that use
     * this rate, except paid ones, which never change.
     */
    suspend fun updateRate(id: String, name: String, hourlyCents: Long, overtime: Overtime = Overtime.NONE, applyToExisting: Boolean = false) = write {
        requireAmount(hourlyCents)
        requireOvertime(overtime)
        val now = now()
        db.rateQueries.update(
            name.trim(), hourlyCents,
            overtime.dailyMinutes?.toLong(), overtime.weeklyMinutes?.toLong(), overtime.percent.toLong(), now, id,
        )
        if (applyToExisting) {
            db.timeEntryQueries.applyRate(
                hourlyCents, overtime.dailyMinutes?.toLong(), overtime.weeklyMinutes?.toLong(), overtime.percent.toLong(), now, id,
            )
        }
    }

    suspend fun deleteRate(id: String) = write { db.rateQueries.softDelete(now(), id) }

    // ---- Mileage rates

    suspend fun addMileageRate(accountId: String, name: String, millsPerMile: Long): String = write {
        if (millsPerMile < 0) throw TimeTrackingException("A mileage rate can't be negative.")
        val clean = name.trim()
        db.mileageRateQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.mills_per_mile == millsPerMile && it.name.equals(clean, ignoreCase = true) }
            ?.let { return@write it.id }
        newId().also { db.mileageRateQueries.insert(it, accountId, clean, millsPerMile, now(), now()) }
    }

    /**
     * Like [updateRate]: a changed amount applies to new entries only, unless [applyToExisting], which
     * also updates existing unpaid entries. Paid entries never change.
     */
    suspend fun updateMileageRate(id: String, name: String, millsPerMile: Long, applyToExisting: Boolean = false) = write {
        if (millsPerMile < 0) throw TimeTrackingException("A mileage rate can't be negative.")
        val now = now()
        db.mileageRateQueries.update(name.trim(), millsPerMile, now, id)
        if (applyToExisting) db.timeEntryQueries.applyMileageRate(millsPerMile, now, id)
    }

    suspend fun deleteMileageRate(id: String) = write { db.mileageRateQueries.softDelete(now(), id) }

    // ---- Tax rates (invoices copy the percent when they are made, so changes never alter old invoices)

    suspend fun addTaxRate(accountId: String, name: String, percentThousandths: Long): String = write {
        if (percentThousandths < 0) throw TimeTrackingException("A tax rate can't be negative.")
        val clean = name.trim()
        db.taxRateQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.percent_thousandths == percentThousandths && it.name.equals(clean, ignoreCase = true) }
            ?.let { return@write it.id }
        newId().also { db.taxRateQueries.insert(it, accountId, clean, percentThousandths, now(), now()) }
    }

    suspend fun updateTaxRate(id: String, name: String, percentThousandths: Long) = write {
        if (percentThousandths < 0) throw TimeTrackingException("A tax rate can't be negative.")
        db.taxRateQueries.update(name.trim(), percentThousandths, now(), id)
    }

    suspend fun deleteTaxRate(id: String) = write { db.taxRateQueries.softDelete(now(), id) }

    // ----

    private suspend fun <T> write(block: () -> T): T = withContext(ioContext) {
        db.transactionWithResult { block() }
    }

    private fun now() = clock.now().toEpochMilliseconds()

    private fun requireName(name: String): String =
        name.trim().ifEmpty { throw TimeTrackingException("Enter a name.") }

    private fun requireAmount(cents: Long) {
        if (cents < 0) throw TimeTrackingException("A rate can't be negative.")
    }

    private fun requireOvertime(o: Overtime) {
        if ((o.dailyMinutes ?: 0) < 0 || (o.weeklyMinutes ?: 0) < 0) throw TimeTrackingException("Overtime hours can't be negative.")
        if (o.percent < 100) throw TimeTrackingException("Overtime pay must be at least 100% of the rate.")
    }
}
