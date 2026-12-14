package com.timewatch.shared.model

import com.timewatch.shared.money.formatMoney

data class Client(val id: String, val name: String, val defaultRateId: String?, val deleted: Boolean)

data class Project(
    val id: String,
    val clientId: String?,
    val name: String,
    val defaultRateId: String?,
    val deleted: Boolean,
)

data class Task(val id: String, val name: String, val deleted: Boolean)

data class Rate(val id: String, val name: String, val hourlyCents: Long, val deleted: Boolean) {
    /** "Standard · $75.00/h", or just "$75.00/h" for an unnamed rate. */
    fun label(currency: String): String {
        val amount = "${formatMoney(hourlyCents, currency)}/h"
        return if (name.isBlank()) amount else "$name · $amount"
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
) {
    private val clientsById by lazy { clients.associateBy { it.id } }
    private val projectsById by lazy { projects.associateBy { it.id } }
    private val tasksById by lazy { tasks.associateBy { it.id } }
    private val ratesById by lazy { rates.associateBy { it.id } }

    val activeClients: List<Client> by lazy { clients.filterNot { it.deleted }.sortedBy { it.name.lowercase() } }
    val activeProjects: List<Project> by lazy { projects.filterNot { it.deleted }.sortedBy { it.name.lowercase() } }
    val activeTasks: List<Task> by lazy { tasks.filterNot { it.deleted }.sortedBy { it.name.lowercase() } }
    val activeRates: List<Rate> by lazy { rates.filterNot { it.deleted }.sortedBy { it.hourlyCents } }

    fun client(id: String?): Client? = id?.let(clientsById::get)
    fun project(id: String?): Project? = id?.let(projectsById::get)
    fun task(id: String?): Task? = id?.let(tasksById::get)
    fun rate(id: String?): Rate? = id?.let(ratesById::get)

    /** Active projects of [clientId], or all active projects when no client is chosen. */
    fun projectsFor(clientId: String?): List<Project> =
        if (clientId == null) activeProjects else activeProjects.filter { it.clientId == clientId }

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
        val defaultRate = catalog.client(id)?.defaultRateId
        return copy(
            clientId = id,
            projectId = if (keepProject) projectId else null,
            rateId = defaultRate ?: rateId,
        )
    }

    fun withProject(id: String?, catalog: Catalog): WorkSelection {
        val project = catalog.project(id) ?: return copy(projectId = null)
        val clientId = project.clientId ?: clientId
        val defaultRate = project.defaultRateId ?: catalog.client(clientId)?.defaultRateId
        return copy(clientId = clientId, projectId = project.id, rateId = defaultRate ?: rateId)
    }

    fun withTask(id: String?): WorkSelection = copy(taskId = id)

    fun withRate(id: String?): WorkSelection = copy(rateId = id)

    companion object {
        val NONE = WorkSelection()
    }
}
