package com.timewatch.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.Client
import com.timewatch.shared.model.Project
import com.timewatch.shared.model.Rate
import com.timewatch.shared.model.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid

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
        db.clientQueries.selectAll(accountId).asFlow().mapToList(ioContext),
        db.projectQueries.selectAll(accountId).asFlow().mapToList(ioContext),
        db.taskQueries.selectAll(accountId).asFlow().mapToList(ioContext),
        db.rateQueries.selectAll(accountId).asFlow().mapToList(ioContext),
    ) { clients, projects, tasks, rates ->
        Catalog(
            clients = clients.map { Client(it.id, it.name, it.default_rate_id, it.deleted_at != null) },
            projects = projects.map { Project(it.id, it.client_id, it.name, it.default_rate_id, it.deleted_at != null) },
            tasks = tasks.map { Task(it.id, it.name, it.deleted_at != null) },
            rates = rates.map { Rate(it.id, it.name, it.hourly_cents, it.deleted_at != null) },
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

    suspend fun updateClient(accountId: String, id: String, name: String, defaultRateId: String?) = write {
        val clean = requireName(name)
        if (db.clientQueries.selectAll(accountId).executeAsList()
                .any { it.id != id && it.deleted_at == null && it.name.equals(clean, ignoreCase = true) }
        ) throw TimeTrackingException("A client named \"$clean\" already exists.")
        db.clientQueries.update(clean, defaultRateId, now(), id)
    }

    /** Also removes the client's projects from the pickers. Existing entries keep their history. */
    suspend fun deleteClient(id: String) = write {
        val now = now()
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

    suspend fun deleteProject(id: String) = write { db.projectQueries.softDelete(now(), id) }

    // ---- Tasks

    suspend fun addTask(accountId: String, name: String): String = write {
        val clean = requireName(name)
        db.taskQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.name.equals(clean, ignoreCase = true) }
            ?.let { return@write it.id }
        newId().also { db.taskQueries.insert(it, accountId, clean, now(), now()) }
    }

    suspend fun updateTask(accountId: String, id: String, name: String) = write {
        val clean = requireName(name)
        if (db.taskQueries.selectAll(accountId).executeAsList()
                .any { it.id != id && it.deleted_at == null && it.name.equals(clean, ignoreCase = true) }
        ) throw TimeTrackingException("A task named \"$clean\" already exists.")
        db.taskQueries.update(clean, now(), id)
    }

    suspend fun deleteTask(id: String) = write { db.taskQueries.softDelete(now(), id) }

    // ---- Rates

    suspend fun addRate(accountId: String, name: String, hourlyCents: Long): String = write {
        requireAmount(hourlyCents)
        val clean = name.trim()
        db.rateQueries.selectAll(accountId).executeAsList()
            .firstOrNull { it.deleted_at == null && it.hourly_cents == hourlyCents && it.name.equals(clean, ignoreCase = true) }
            ?.let { return@write it.id }
        newId().also { db.rateQueries.insert(it, accountId, clean, hourlyCents, now(), now()) }
    }

    /** Changing a rate's amount affects new work only; entries keep the rate they were recorded with. */
    suspend fun updateRate(id: String, name: String, hourlyCents: Long) = write {
        requireAmount(hourlyCents)
        db.rateQueries.update(name.trim(), hourlyCents, now(), id)
    }

    suspend fun deleteRate(id: String) = write { db.rateQueries.softDelete(now(), id) }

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
}
