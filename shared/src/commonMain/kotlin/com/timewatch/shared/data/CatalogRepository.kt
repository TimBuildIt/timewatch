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
import com.timewatch.shared.model.RateMode
import com.timewatch.shared.model.Task
import com.timewatch.shared.model.TaxRate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid

/** Which existing entries a changed rate is copied onto (by billing status). */
data class ApplyRateTo(val statuses: List<String>) {
    companion object {
        val Uninvoiced = ApplyRateTo(listOf("unbilled"))
        val Invoiced = ApplyRateTo(listOf("invoiced"))
        val All = ApplyRateTo(listOf("unbilled", "invoiced", "paid"))

        /** Null when nothing is picked (existing entries stay as they are). */
        fun of(statuses: Collection<com.timewatch.shared.model.BillingStatus>): ApplyRateTo? =
            statuses.takeIf { it.isNotEmpty() }?.let { s -> ApplyRateTo(s.sortedBy { it.ordinal }.map { it.dbValue }) }
    }
}

/** A client's, project's or task's default rate as edited on it. */
data class ItemRateEdit(
    val mode: RateMode,
    /** The rates-list choice (kept even while [mode] is not List). */
    val listRateId: String?,
    /** Its own rate per hour; null removes it. Kept even while [mode] is not Own. */
    val ownCents: Long?,
    val overtime: Overtime = Overtime.NONE,
    /** Also copy a changed own rate onto existing unpaid entries with it. */
    val applyToExisting: Boolean = false,
)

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
        // Imported or combined items may have a default rate without saying where it comes from.
        val owned = rates.filter { it.client_id != null || it.project_id != null }.associate { it.id to (it.client_id ?: it.project_id) }
        fun mode(saved: String, defaultRate: String?, id: String): RateMode = RateMode.of(saved).let {
            if (it != RateMode.Off || defaultRate == null) it else if (owned[defaultRate] == id) RateMode.Own else RateMode.List
        }
        fun listRate(saved: String, defaultRate: String?, listRate: String?, id: String) = listRate ?: defaultRate.takeIf { mode(saved, defaultRate, id) == RateMode.List }
        Catalog(
            clients = clients.map {
Client(
                    it.id, it.name, it.default_rate_id, it.deleted_at != null, ContactInfo(it.address, it.phone, it.email, it.notes),
                    archived = it.archived != 0L, rateMode = mode(it.rate_mode, it.default_rate_id, it.id), listRateId = listRate(it.rate_mode, it.default_rate_id, it.list_rate_id, it.id),
                )
            },
            projects = projects.map {
                Project(
                    it.id, it.client_id, it.name, it.default_rate_id, it.deleted_at != null, archived = it.archived != 0L,
                    rateMode = mode(it.rate_mode, it.default_rate_id, it.id), listRateId = listRate(it.rate_mode, it.default_rate_id, it.list_rate_id, it.id),
                )
            },
            tasks = tasks.map {
                Task(it.id, it.project_id, it.name, it.deleted_at != null, archived = it.archived != 0L, defaultRateId = it.default_rate_id, rateMode = RateMode.of(it.rate_mode), listRateId = it.list_rate_id)
            },
            rates = rates.map {
                Rate(
                    it.id, it.name, it.hourly_cents, it.deleted_at != null,
                    Overtime(it.overtime_daily_minutes?.toInt(), it.overtime_weekly_minutes?.toInt(), it.overtime_percent.toInt()),
                    clientId = it.client_id,
                    projectId = it.project_id,
                    taskId = it.task_id,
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
        newId().also {
            db.clientQueries.insert(it, accountId, clean, defaultRateId, now(), now())
            if (defaultRateId != null) db.clientQueries.setRate("List", defaultRateId, defaultRateId, now(), it)
        }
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
        val ownId = db.rateQueries.selectAll(accountId).executeAsList().firstOrNull { it.client_id == id && it.deleted_at == null }?.id
        val mode = when { defaultRate == null -> RateMode.Off; defaultRate == ownId -> RateMode.Own; else -> RateMode.List }
        db.clientQueries.setRate(mode.name, defaultRate.takeIf { mode == RateMode.List }, defaultRate, now(), id)
        contact?.let { c -> db.clientQueries.updateContact(c.address.trim(), c.phone.trim(), c.email.trim(), c.notes.trim(), now(), id) }
    }

    /** Name and contact details only; the rate is saved with [setItemRate]. */
    suspend fun updateClientDetails(accountId: String, id: String, name: String, contact: ContactInfo) = write {
        val clean = requireName(name)
        if (db.clientQueries.selectAll(accountId).executeAsList()
                .any { it.id != id && it.deleted_at == null && it.name.equals(clean, ignoreCase = true) }
        ) throw TimeTrackingException("A client named \"$clean\" already exists.")
        db.clientQueries.updateName(clean, now(), id)
        db.clientQueries.updateContact(contact.address.trim(), contact.phone.trim(), contact.email.trim(), contact.notes.trim(), now(), id)
    }

    /** Name and client only; the rate is saved with [setItemRate]. */
    suspend fun updateProjectDetails(accountId: String, id: String, name: String, clientId: String?) = write {
        val clean = requireName(name)
        if (db.projectQueries.selectAll(accountId).executeAsList().any {
                it.id != id && it.deleted_at == null && it.client_id == clientId && it.name.equals(clean, ignoreCase = true)
            }
        ) throw TimeTrackingException("That client already has a project named \"$clean\".")
        db.projectQueries.updateInfo(clientId, clean, now(), id)
    }

    /**
     * The default rate of a client, project or task. Both the rates-list choice and the own rate are kept
     * whichever is used; [ItemRateEdit.ownCents] null removes the own rate. The most specific one wins
     * when working: task, then project, then client.
     */
    suspend fun setItemRate(accountId: String, kind: CatalogKind, id: String, edit: ItemRateEdit) = write {
        val now = now()
        if (edit.mode == RateMode.List && edit.listRateId == null) throw TimeTrackingException("Pick a rate from the list, or turn the default rate off.")
        if (edit.mode == RateMode.Own && edit.ownCents == null) throw TimeTrackingException("Enter the rate per hour, or turn the default rate off.")
        val existing = db.rateQueries.selectAll(accountId).executeAsList().firstOrNull { r ->
            r.deleted_at == null && when (kind) {
                CatalogKind.Client -> r.client_id == id
                CatalogKind.Project -> r.project_id == id
                CatalogKind.Task -> r.task_id == id
            }
        }
        val o = edit.overtime
        val ownId = when {
            edit.ownCents == null -> { existing?.let { db.rateQueries.softDelete(now, it.id) }; null }
            existing != null -> {
                requireAmount(edit.ownCents); requireOvertime(o)
                db.rateQueries.update(existing.name, edit.ownCents, o.dailyMinutes?.toLong(), o.weeklyMinutes?.toLong(), o.percent.toLong(), now, existing.id)
                if (edit.applyToExisting) {
                    db.timeEntryQueries.applyRate(edit.ownCents, o.dailyMinutes?.toLong(), o.weeklyMinutes?.toLong(), o.percent.toLong(), now, existing.id)
                }
                existing.id
            }
            else -> {
                requireAmount(edit.ownCents); requireOvertime(o)
                newId().also {
                    db.rateQueries.insertOwned(
                        it, accountId,
                        id.takeIf { kind == CatalogKind.Client }, id.takeIf { kind == CatalogKind.Project }, id.takeIf { kind == CatalogKind.Task },
                        edit.ownCents, o.dailyMinutes?.toLong(), o.weeklyMinutes?.toLong(), o.percent.toLong(), now, now,
                    )
                }
            }
        }
        val effective = when (edit.mode) {
            RateMode.Off -> null
            RateMode.List -> edit.listRateId
            RateMode.Own -> ownId
        }
        when (kind) {
            CatalogKind.Client -> db.clientQueries.setRate(edit.mode.name, edit.listRateId, effective, now, id)
            CatalogKind.Project -> db.projectQueries.setRate(edit.mode.name, edit.listRateId, effective, now, id)
            CatalogKind.Task -> db.taskQueries.setRate(edit.mode.name, edit.listRateId, effective, now, id)
        }
    }

    /**
     * Puts the rate that applies to [id] (its own default, else the one above it) on all its existing entries
     * with the chosen billing statuses, including entries in the projects and tasks under it.
     */
    suspend fun applyItemRate(accountId: String, kind: CatalogKind, id: String, to: ApplyRateTo) = write {
        val clients = db.clientQueries.selectAll(accountId).executeAsList().associateBy { it.id }
        val projects = db.projectQueries.selectAll(accountId).executeAsList().associateBy { it.id }
        val tasks = db.taskQueries.selectAll(accountId).executeAsList().associateBy { it.id }
        fun clientRate(c: String?) = clients[c]?.default_rate_id
        fun projectRate(p: String?) = projects[p]?.let { it.default_rate_id ?: clientRate(it.client_id) }
        val rateId = when (kind) {
            CatalogKind.Client -> clientRate(id)
            CatalogKind.Project -> projectRate(id)
            CatalogKind.Task -> tasks[id]?.let { it.default_rate_id ?: projectRate(it.project_id) }
        } ?: throw TimeTrackingException("There is no rate to apply. Turn the default rate on here or above.")
        val r = db.rateQueries.selectById(rateId).executeAsOne()
        val args = listOf(r.overtime_daily_minutes, r.overtime_weekly_minutes)
        val now = now()
        when (kind) {
            CatalogKind.Client -> db.timeEntryQueries.applyRateToClient(rateId, r.hourly_cents, args[0], args[1], r.overtime_percent, now, id, to.statuses)
            CatalogKind.Project -> db.timeEntryQueries.applyRateToProject(rateId, r.hourly_cents, args[0], args[1], r.overtime_percent, now, id, to.statuses)
            CatalogKind.Task -> db.timeEntryQueries.applyRateToTask(rateId, r.hourly_cents, args[0], args[1], r.overtime_percent, now, id, to.statuses)
        }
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
        newId().also {
            db.projectQueries.insert(it, accountId, clientId, clean, defaultRateId, now(), now())
            if (defaultRateId != null) db.projectQueries.setRate("List", defaultRateId, defaultRateId, now(), it)
        }
    }

    suspend fun updateProject(accountId: String, id: String, name: String, clientId: String?, defaultRateId: String?) = write {
        val clean = requireName(name)
        if (db.projectQueries.selectAll(accountId).executeAsList().any {
                it.id != id && it.deleted_at == null && it.client_id == clientId && it.name.equals(clean, ignoreCase = true)
            }
        ) throw TimeTrackingException("That client already has a project named \"$clean\".")
        db.projectQueries.update(clientId, clean, defaultRateId, now(), id)
        db.projectQueries.setRate(if (defaultRateId == null) "Off" else "List", defaultRateId, defaultRateId, now(), id)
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

    // ---- Archive, combine, convert

    /** Archived items stay everywhere except the Home screen's pickers. */
    suspend fun setArchived(kind: CatalogKind, ids: Collection<String>, archived: Boolean) = write {
        val now = now()
        val value = if (archived) 1L else 0L
        ids.forEach { id ->
            when (kind) {
                CatalogKind.Client -> db.clientQueries.setArchived(value, now, id)
                CatalogKind.Project -> db.projectQueries.setArchived(value, now, id)
                CatalogKind.Task -> db.taskQueries.setArchived(value, now, id)
            }
        }
    }

    /**
     * Folds [others] into [keepId] (all of [kind]): their projects / tasks and entries move to it, matching
     * names merge, and the others are deleted. Clients' invoices move too. Entries keep their rates and amounts.
     */
    suspend fun combine(accountId: String, kind: CatalogKind, keepId: String, others: Collection<String>) = write {
        val reshape = Reshape(accountId)
        others.filter { it != keepId }.forEach { id ->
            val target = when (kind) {
                CatalogKind.Client -> reshape.underClient(keepId)
                CatalogKind.Project -> reshape.underProject(keepId)
                CatalogKind.Task -> reshape.intoTask(keepId)
            }
            reshape.relocate(kind, id, target)
        }
    }

    /**
     * Turns each of [ids] (of [kind]) into a [to] with the same name, everything under it moving one level
     * up or down with it. A new task goes in project [parentId]; a new project goes to client [parentId]
     * (null: no client). Levels that no longer fit are kept in the task name: "Project – Task".
     */
    suspend fun convert(accountId: String, kind: CatalogKind, ids: Collection<String>, to: CatalogKind, parentId: String?) = write {
        if (to == kind) throw TimeTrackingException("Pick a different type.")
        if (parentId != null && parentId in ids) throw TimeTrackingException("Pick a parent that isn't one of the selected items.")
        if (kind == CatalogKind.Client && to == CatalogKind.Task && parentId != null &&
            db.projectQueries.selectAll(accountId).executeAsList().firstOrNull { it.id == parentId }?.client_id in ids
        ) throw TimeTrackingException("Pick a project that doesn't belong to one of the selected clients.")
        val reshape = Reshape(accountId)
        ids.forEach { id ->
            val name = reshape.name(kind, id)
            val target = when (to) {
                CatalogKind.Client -> reshape.underClient(clientNamed(accountId, name, reshape::markNew))
                CatalogKind.Project -> reshape.underProject(projectNamed(accountId, name, parentId, reshape::markNew))
                CatalogKind.Task -> {
                    val project = parentId ?: throw TimeTrackingException("Pick the project the tasks go in.")
                    reshape.tasksNamed(name, project)
                }
            }
            reshape.relocate(kind, id, target)
        }
    }

    /** Where something ends up: (client, project, task) for the names below the item being moved. */
    private fun interface Placement {
        fun place(below: List<String>): Triple<String?, String?, String?>
    }

    private inner class Reshape(private val accountId: String) {
        private val now = now()
        /** Items made for this move that haven't taken over the settings of what they replace yet. */
        private val fresh = HashSet<String>()
        fun markNew(id: String) { fresh += id }
        private fun clients() = db.clientQueries.selectAll(accountId).executeAsList()
        private fun projects() = db.projectQueries.selectAll(accountId).executeAsList()
        private fun tasks() = db.taskQueries.selectAll(accountId).executeAsList()

        fun name(kind: CatalogKind, id: String): String = when (kind) {
            CatalogKind.Client -> clients().first { it.id == id }.name
            CatalogKind.Project -> projects().first { it.id == id }.name
            CatalogKind.Task -> tasks().first { it.id == id }.name
        }

        /** Into client [clientId]: the first name below becomes a project, the rest a task. */
        fun underClient(clientId: String) = Placement { below ->
            val project = below.firstOrNull()?.let { projectNamed(accountId, it, clientId, ::markNew) }
            val task = below.drop(1).joinName()?.let { taskNamed(accountId, it, project, ::markNew) }
            Triple(clientId, project, task)
        }

        /** Into project [projectId]: the names below become one task. */
        fun underProject(projectId: String) = Placement { below ->
            val client = projects().first { it.id == projectId }.client_id
            Triple(client, projectId, below.joinName()?.let { taskNamed(accountId, it, projectId, ::markNew) })
        }

        /** Into task [taskId] itself (names below, if any, make sibling tasks "Task – below"). */
        fun intoTask(taskId: String) = Placement { below ->
            val task = tasks().first { it.id == taskId }
            val client = projects().firstOrNull { it.id == task.project_id }?.client_id
            val id = if (below.isEmpty()) taskId else taskNamed(accountId, (listOf(task.name) + below).joinName()!!, task.project_id, ::markNew)
            Triple(client, task.project_id, id)
        }

        /** Tasks named "[base]" or "[base] – below" in project [projectId]. */
        fun tasksNamed(base: String, projectId: String) = Placement { below ->
            val client = projects().first { it.id == projectId }.client_id
            Triple(client, projectId, taskNamed(accountId, (listOf(base) + below).joinName()!!, projectId, ::markNew))
        }

        fun relocate(kind: CatalogKind, id: String, target: Placement) {
            val projectRows = projects()
            val taskRows = tasks()
            val projectName = projectRows.associate { it.id to it.name }
            val taskName = taskRows.associate { it.id to it.name }
            // The item's own projects and tasks, so empty ones move too.
            // A new item takes over the default rate and archived state of the one it replaces; one that was there keeps its own.
            fun place(from: CatalogKind, fromId: String, below: List<String>) = carrySettings(from, fromId, target.place(below))
            when (kind) {
                CatalogKind.Client -> {
                    place(CatalogKind.Client, id, emptyList())
                    projectRows.filter { it.client_id == id && it.deleted_at == null }.forEach { p ->
                        place(CatalogKind.Project, p.id, listOf(p.name))
                        taskRows.filter { it.project_id == p.id && it.deleted_at == null }.forEach { t -> place(CatalogKind.Task, t.id, listOf(p.name, t.name)) }
                    }
                }
                CatalogKind.Project -> {
                    place(CatalogKind.Project, id, emptyList())
                    taskRows.filter { it.project_id == id && it.deleted_at == null }.forEach { t -> place(CatalogKind.Task, t.id, listOf(t.name)) }
                }
                CatalogKind.Task -> place(CatalogKind.Task, id, emptyList())
            }
            // Its entries.
            db.timeEntryQueries.selectAllActive(accountId).executeAsList().forEach { e ->
                val below = when (kind) {
                    CatalogKind.Client -> if (e.client_id != id) return@forEach else listOfNotNull(e.project_id?.let(projectName::get), e.task_id?.let(taskName::get))
                    CatalogKind.Project -> if (e.project_id != id) return@forEach else listOfNotNull(e.task_id?.let(taskName::get))
                    CatalogKind.Task -> if (e.task_id != id) return@forEach else emptyList()
                }
                val (client, project, task) = target.place(below)
                db.timeEntryQueries.moveWork(client, project, task, now, e.id)
            }
            when (kind) {
                CatalogKind.Client -> {
                    val (newClient, newProject, _) = target.place(emptyList())
                    db.invoiceQueries.moveClient(newClient, now, id)
                    // Only when it became (part of) a client: a client turned into a project doesn't set its new client's rate.
                    if (newClient != null && newProject == null) keepClientRate(id, newClient)
                    projectRows.filter { it.client_id == id && it.deleted_at == null }.forEach { db.taskQueries.softDeleteForProject(now, it.id) }
                    db.projectQueries.softDeleteForClient(now, id)
                    db.clientQueries.softDelete(now, id)
                }
                CatalogKind.Project -> {
                    db.taskQueries.softDeleteForProject(now, id)
                    db.projectQueries.softDelete(now, id)
                }
                CatalogKind.Task -> db.taskQueries.softDelete(now, id)
            }
        }

        /** Copies the default rate (own or from the list) and archived state of [fromId] onto the item it became, if that item is new. */
        private fun carrySettings(from: CatalogKind, fromId: String, to: Triple<String?, String?, String?>) {
            val (client, project, task) = to
            val toKind = if (task != null) CatalogKind.Task else if (project != null) CatalogKind.Project else CatalogKind.Client
            val toId = task ?: project ?: client ?: return
            if (!fresh.remove(toId)) return
            val (settings, archived) = when (from) {
                CatalogKind.Client -> clients().first { it.id == fromId }.let { Triple(it.rate_mode, it.list_rate_id, it.default_rate_id) to it.archived }
                CatalogKind.Project -> projects().first { it.id == fromId }.let { Triple(it.rate_mode, it.list_rate_id, it.default_rate_id) to it.archived }
                CatalogKind.Task -> tasks().first { it.id == fromId }.let { Triple(it.rate_mode, it.list_rate_id, it.default_rate_id) to it.archived }
            }
            val (mode, listRate, defaultRate) = settings
            db.rateQueries.selectAll(accountId).executeAsList().firstOrNull { r ->
                r.deleted_at == null && fromId == when (from) {
                    CatalogKind.Client -> r.client_id
                    CatalogKind.Project -> r.project_id
                    CatalogKind.Task -> r.task_id
                }
            }?.let { own ->
                db.rateQueries.moveOwner(
                    toId.takeIf { toKind == CatalogKind.Client }, toId.takeIf { toKind == CatalogKind.Project }, toId.takeIf { toKind == CatalogKind.Task }, now, own.id,
                )
            }
            when (toKind) {
                CatalogKind.Client -> { db.clientQueries.setRate(mode, listRate, defaultRate, now, toId); db.clientQueries.setArchived(archived, now, toId) }
                CatalogKind.Project -> { db.projectQueries.setRate(mode, listRate, defaultRate, now, toId); db.projectQueries.setArchived(archived, now, toId) }
                CatalogKind.Task -> { db.taskQueries.setRate(mode, listRate, defaultRate, now, toId); db.taskQueries.setArchived(archived, now, toId) }
            }
        }

        /** A client folded into [into] hands over its own rate and default rate when [into] has none. */
        private fun keepClientRate(from: String, into: String) {
            val rates = db.rateQueries.selectAll(accountId).executeAsList().filter { it.deleted_at == null }
            val own = rates.firstOrNull { it.client_id == from }
            if (own != null && rates.none { it.client_id == into }) db.rateQueries.moveToClient(into, now, own.id)
            val source = clients().first { it.id == from }
            val target = clients().first { it.id == into }
            val usable = source.default_rate_id?.takeIf { rate -> rates.any { it.id == rate && (it.client_id == null || it.id == own?.id) } }
            if (target.default_rate_id == null && usable != null && (usable != own?.id || rates.none { it.client_id == into })) {
                if (usable == own?.id) db.clientQueries.setRate(RateMode.Own.name, target.list_rate_id, usable, now, into)
                else db.clientQueries.setRate(RateMode.List.name, usable, usable, now, into)
            }
        }
    }

    private fun List<String>.joinName(): String? = filter { it.isNotBlank() }.joinToString(" – ").ifEmpty { null }

    private fun clientNamed(accountId: String, name: String, onNew: (String) -> Unit): String =
        db.clientQueries.selectAll(accountId).executeAsList().firstOrNull { it.deleted_at == null && it.name.equals(name, ignoreCase = true) }?.id
            ?: newId().also { db.clientQueries.insert(it, accountId, name.trim(), null, now(), now()); onNew(it) }

    private fun projectNamed(accountId: String, name: String, clientId: String?, onNew: (String) -> Unit): String =
        db.projectQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.client_id == clientId && it.name.equals(name, ignoreCase = true) }?.id
            ?: newId().also { db.projectQueries.insert(it, accountId, clientId, name.trim(), null, now(), now()); onNew(it) }

    private fun taskNamed(accountId: String, name: String, projectId: String?, onNew: (String) -> Unit): String =
        db.taskQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.project_id == projectId && it.name.equals(name, ignoreCase = true) }?.id
            ?: newId().also { db.taskQueries.insert(it, accountId, name.trim(), projectId, now(), now()); onNew(it) }

    // ---- Rates

    suspend fun addRate(accountId: String, name: String, hourlyCents: Long, overtime: Overtime = Overtime.NONE): String = write {
        requireAmount(hourlyCents)
        requireOvertime(overtime)
        val clean = name.trim()
        db.rateQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.client_id == null && it.project_id == null && it.task_id == null && it.hourly_cents == hourlyCents && it.name.equals(clean, ignoreCase = true) }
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
    suspend fun updateRate(id: String, name: String, hourlyCents: Long, overtime: Overtime = Overtime.NONE, applyToExisting: Boolean = false, applyTo: ApplyRateTo? = null) = write {
        requireAmount(hourlyCents)
        requireOvertime(overtime)
        val now = now()
        db.rateQueries.update(
            name.trim(), hourlyCents,
            overtime.dailyMinutes?.toLong(), overtime.weeklyMinutes?.toLong(), overtime.percent.toLong(), now, id,
        )
        if (applyTo != null) {
            db.timeEntryQueries.applyRateWithStatus(
                hourlyCents, overtime.dailyMinutes?.toLong(), overtime.weeklyMinutes?.toLong(), overtime.percent.toLong(), now, id, applyTo.statuses,
            )
        } else         if (applyToExisting) {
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

/** The three levels of the client tree. */
enum class CatalogKind(val label: String) { Client("Client"), Project("Project"), Task("Task") }
