package com.timewatch.shared.model

import com.timewatch.shared.money.formatMoney

data class Client(
    val id: String,
    val name: String,
    val defaultRateId: String?,
    val deleted: Boolean,
    val contact: ContactInfo = ContactInfo(),
    /** Kept, but left out of the Home screen's pickers. */
    val archived: Boolean = false,
    val rateMode: RateMode = RateMode.Off,
    /** The rates-list choice, kept while the own rate is used. */
    val listRateId: String? = null,
)

/** Where a client's, project's or task's default rate comes from. */
enum class RateMode {
    /** No default rate here (a project or task then uses the one above it). */
    Off,
    /** A rate from the rates list. */
    List,
    /** Its own rate, set on the item itself. */
    Own;

    companion object {
        fun of(name: String?): RateMode = entries.firstOrNull { it.name == name } ?: Off
    }
}

/** Address, phone, email and notes, e.g. of a client (for invoices). */
data class ContactInfo(val address: String = "", val phone: String = "", val email: String = "", val notes: String = "") {
    val isEmpty: Boolean get() = address.isBlank() && phone.isBlank() && email.isBlank()
}

data class Project(
    val id: String,
    val clientId: String?,
    val name: String,
    val defaultRateId: String?,
    val deleted: Boolean,
    /** Kept, but left out of the Home screen's pickers. */
    val archived: Boolean = false,
    val rateMode: RateMode = RateMode.Off,
    val listRateId: String? = null,
)

/** A piece of work inside a project. [projectId] is null only for tasks from before tasks belonged to projects. */
data class Task(
    val id: String,
    val projectId: String?,
    val name: String,
    val deleted: Boolean,
    val archived: Boolean = false,
    val defaultRateId: String? = null,
    val rateMode: RateMode = RateMode.Off,
    val listRateId: String? = null,
)

/**
 * Overtime rule of a [Rate]: worked time past [dailyMinutes] in a day or [weeklyMinutes] in a week
 * (counting only time on that rate) is paid at [percent] of the rate. Null thresholds are off.
 */
data class Overtime(val dailyMinutes: Int?, val weeklyMinutes: Int?, val percent: Int = 150) {
    val isConfigured: Boolean get() = dailyMinutes != null || weeklyMinutes != null

    companion object {
        val NONE = Overtime(null, null)
    }
}

/** A mileage rate in mills (tenths of a cent) per mile, so 72.5 cents is 725. */
data class MileageRate(val id: String, val name: String, val millsPerMile: Long, val deleted: Boolean) {
    /** "IRS · $0.725/mi" or "$0.725/mi". */
    fun label(currency: String): String {
        val amount = "${formatMills(millsPerMile, currency)}/mi"
        return if (name.isBlank()) amount else "$name · $amount"
    }
}

/** 725 mills → "$0.725", 700 → "$0.70". */
fun formatMills(mills: Long, currency: String): String =
    if (mills % 10 == 0L) formatMoney(mills / 10, currency)
    else formatMoney(mills / 10, currency) + (mills % 10).toString()

data class Rate(
    val id: String,
    val name: String,
    val hourlyCents: Long,
    val deleted: Boolean,
    val overtime: Overtime = Overtime.NONE,
    /** Set for a client's own rate: edited on the client and listed apart from the shared rates. */
    val clientId: String? = null,
    /** Set for a project's own rate. */
    val projectId: String? = null,
    /** Set for a task's own rate. */
    val taskId: String? = null,
) {
    /** An own rate of a client, project or task rather than one on the rates list. */
    val isOwned: Boolean get() = clientId != null || projectId != null || taskId != null

    /** "Standard · $75.00/h", or just "$75.00/h" for an unnamed rate; "Client rate · $75.00/h" for a client's own. "+OT" when overtime is set. */
    fun label(currency: String): String {
        val amount = "${formatMoney(hourlyCents, currency)}/h"
        val shownName = name.ifBlank {
            when {
                taskId != null -> "Task rate"
                projectId != null -> "Project rate"
                clientId != null -> "Client rate"
                else -> ""
            }
        }
        val base = if (shownName.isBlank()) amount else "$shownName · $amount"
        return if (overtime.isConfigured) "$base +OT" else base
    }
}

/**
 * Clients, projects, tasks and rates of one account. Deleted items are kept so existing
 * entries can still show their names; pickers only offer the active ones.
 */
data class Catalog(
    val clients: List<Client> = emptyList(),
    val projects: List<Project> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val rates: List<Rate> = emptyList(),
    val mileageRates: List<MileageRate> = emptyList(),
    val taxRates: List<TaxRate> = emptyList(),
) {
    private val taxById by lazy { taxRates.associateBy { it.id } }
    val activeTaxRates: List<TaxRate> by lazy { taxRates.filterNot { it.deleted }.sortedBy { it.percentThousandths } }
    fun taxRate(id: String?): TaxRate? = id?.let(taxById::get)

    private val clientsById by lazy { clients.associateBy { it.id } }
    private val projectsById by lazy { projects.associateBy { it.id } }
    private val tasksById by lazy { tasks.associateBy { it.id } }
    private val ratesById by lazy { rates.associateBy { it.id } }
    private val mileageById by lazy { mileageRates.associateBy { it.id } }

    val activeClients: List<Client> by lazy { clients.filterNot { it.deleted }.sortedBy { it.name.lowercase() } }
    val activeProjects: List<Project> by lazy { projects.filterNot { it.deleted }.sortedBy { it.name.lowercase() } }
    val activeTasks: List<Task> by lazy { tasks.filterNot { it.deleted }.sortedBy { it.name.lowercase() } }
    /** The rates list: shared rates only, not clients' own rates. */
    val activeRates: List<Rate> by lazy { rates.filter { !it.deleted && !it.isOwned }.sortedBy { it.hourlyCents } }
    /** Own rates of clients, projects and tasks (shown apart on the Rates tab). */
    val ownedRates: List<Rate> by lazy { rates.filter { !it.deleted && it.isOwned } }

    /** [clientId]'s own rate, if it has one. */
    fun clientRate(clientId: String?): Rate? = clientId?.let { id -> rates.firstOrNull { !it.deleted && it.clientId == id } }

    fun projectRate(projectId: String?): Rate? = projectId?.let { id -> rates.firstOrNull { !it.deleted && it.projectId == id } }
    fun taskRate(taskId: String?): Rate? = taskId?.let { id -> rates.firstOrNull { !it.deleted && it.taskId == id } }

    /** Rates to pick from for this work: the task's, project's and client's own rates first, then the rates list. */
    fun ratesFor(clientId: String?, projectId: String? = null, taskId: String? = null): List<Rate> =
        listOfNotNull(taskRate(taskId), projectRate(projectId), clientRate(clientId)).distinctBy { it.id } + activeRates

    /** The default rate for this work: the task's if it has one, else the project's, else the client's. */
    fun defaultRateFor(clientId: String?, projectId: String?, taskId: String?): String? =
        listOf(task(taskId)?.defaultRateId, project(projectId)?.defaultRateId, client(clientId)?.defaultRateId)
            .firstOrNull { it != null && rate(it)?.deleted != true }
    val activeMileageRates: List<MileageRate> by lazy { mileageRates.filterNot { it.deleted }.sortedBy { it.millsPerMile } }

    fun client(id: String?): Client? = id?.let(clientsById::get)
    fun project(id: String?): Project? = id?.let(projectsById::get)
    fun task(id: String?): Task? = id?.let(tasksById::get)
    fun rate(id: String?): Rate? = id?.let(ratesById::get)
    fun mileageRate(id: String?): MileageRate? = id?.let(mileageById::get)

    /** Active projects of [clientId], or all active projects when no client is chosen. */
    fun projectsFor(clientId: String?): List<Project> =
        if (clientId == null) activeProjects else activeProjects.filter { it.clientId == clientId }

    /** Active tasks of [projectId], plus tasks from before tasks belonged to projects. */
    fun tasksFor(projectId: String?): List<Task> =
        activeTasks.filter { it.projectId == null || it.projectId == projectId }

    /**
     * [work] without a client, project or task that has been deleted (or combined into another) since it was
     * chosen, so new time never goes to something that is gone.
     */
    fun withoutDeleted(work: WorkSelection): WorkSelection {
        val clientGone = client(work.clientId)?.deleted == true
        val projectGone = clientGone || project(work.projectId)?.deleted == true
        val taskGone = projectGone || task(work.taskId)?.deleted == true
        if (!taskGone) return work
        val kept = work.copy(
            clientId = work.clientId.takeIf { !clientGone },
            projectId = work.projectId.takeIf { !projectGone },
            taskId = null,
        )
        // A rate that belonged to what is gone goes with it.
        val rateGone = rate(work.rateId)?.let {
            (clientGone && it.clientId != null) || (projectGone && it.projectId != null) || it.taskId != null
        } == true
        return if (rateGone) kept.copy(rateId = defaultRateFor(kept.clientId, kept.projectId, null)) else kept
    }

    /** "Acme · Kitchen remodel · Framing" — only the parts that are set. */
    fun describe(selection: WorkSelection): String =
        listOfNotNull(
            client(selection.clientId)?.name,
            project(selection.projectId)?.name,
            task(selection.taskId)?.name,
        ).joinToString(" · ")
}

/**
 * What the user is working on: client, optional project and task, and the rate to bill.
 * The with* functions apply the selection rules, e.g. picking a project also picks its client
 * and its default rate.
 */
data class WorkSelection(
    val clientId: String? = null,
    val projectId: String? = null,
    val taskId: String? = null,
    val rateId: String? = null,
) {
    fun withClient(id: String?, catalog: Catalog): WorkSelection {
        val project = catalog.project(projectId)
        val keepProject = project != null && (project.clientId == null || project.clientId == id)
        val defaultRate = catalog.defaultRateFor(id, if (keepProject) projectId else null, if (keepProject) taskId else null)
        return copy(
            clientId = id,
            projectId = if (keepProject) projectId else null,
            taskId = if (keepProject) taskId else catalog.task(taskId)?.takeIf { it.projectId == null }?.id,
            rateId = defaultRate ?: rateId,
        )
    }

    fun withProject(id: String?, catalog: Catalog): WorkSelection {
        val keepTask = catalog.task(taskId)?.let { it.projectId == null || it.projectId == id } == true
        val project = catalog.project(id) ?: return copy(projectId = null, taskId = if (keepTask) taskId else null)
        val clientId = project.clientId ?: clientId
        val defaultRate = catalog.defaultRateFor(clientId, project.id, if (keepTask) taskId else null)
        return copy(
            clientId = clientId,
            projectId = project.id,
            taskId = if (keepTask) taskId else null,
            rateId = defaultRate ?: rateId,
        )
    }

    /** Picking a task that belongs to a project also picks that project (and its client). */
    fun withTask(id: String?, catalog: Catalog): WorkSelection {
        val owner = catalog.task(id)?.projectId
        val base = if (owner != null && owner != projectId) withProject(owner, catalog) else this
        // A task with its own default rate wins over its project's and client's.
        val taskRate = catalog.task(id)?.defaultRateId
        return base.copy(taskId = id, rateId = taskRate ?: base.rateId)
    }

    fun withRate(id: String?): WorkSelection = copy(rateId = id)

    companion object {
        val NONE = WorkSelection()
    }
}

/**
 * Several companies' catalogs side by side, for combined views (names and rates looked up by id).
 * Ids are UUIDs, so nothing collides. Never add to a merged catalog: each company keeps its own.
 */
fun mergeCatalogs(catalogs: Collection<Catalog>): Catalog = when (catalogs.size) {
    0 -> Catalog()
    1 -> catalogs.first()
    else -> Catalog(
        clients = catalogs.flatMap { it.clients },
        projects = catalogs.flatMap { it.projects },
        tasks = catalogs.flatMap { it.tasks },
        rates = catalogs.flatMap { it.rates },
        mileageRates = catalogs.flatMap { it.mileageRates },
        taxRates = catalogs.flatMap { it.taxRates },
    )
}

/**
 * "+1 555-123-4567": the last ten digits as 3-3-4, after the country code (+1 when none was typed).
 * Anything with fewer than ten or more than fifteen digits, or with letters (an extension), is left as typed.
 */
fun formatPhone(raw: String): String {
    val text = raw.trim()
    if (text.any { it.isLetter() }) return text
    val digits = text.filter { it.isDigit() }
    if (digits.length < 10 || digits.length > 15) return text
    val country = digits.dropLast(10).ifEmpty { "1" }
    val n = digits.takeLast(10)
    return "+$country ${n.substring(0, 3)}-${n.substring(3, 6)}-${n.substring(6)}"
}
