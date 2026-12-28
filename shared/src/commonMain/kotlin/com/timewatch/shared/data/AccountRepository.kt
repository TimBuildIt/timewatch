package com.timewatch.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.ServerAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid

/**
 * The companies (server accounts) on this device. Each company's clients, projects, rates,
 * entries and invoices carry its account id, so they never mix.
 */
class AccountRepository(
    private val db: TimewatchDatabase,
    private val clock: Clock = Clock.System,
    private val newId: () -> String = { Uuid.random().toString() },
    private val ioContext: CoroutineContext = Dispatchers.Default,
) {
    fun activeAccounts(): List<ServerAccount> =
        db.serverAccountQueries.selectActive().executeAsList().map {
            ServerAccount(it.id, it.display_name, it.server_url, it.employee_id)
        }

    fun observe(): Flow<List<ServerAccount>> =
        db.serverAccountQueries.selectActive().asFlow().mapToList(ioContext).map { rows ->
            rows.map { ServerAccount(it.id, it.display_name, it.server_url, it.employee_id) }
        }

    /**
     * The first install has one local-only account. When the user later connects this device to a
     * company server, that account is the one that gets linked, so no existing entries need to move.
     */
    fun ensureDefaultAccount(): ServerAccount = db.transactionWithResult {
        activeAccounts().firstOrNull() ?: run {
            val now = clock.now().toEpochMilliseconds()
            val account = ServerAccount(newId(), "My company", serverUrl = null, employeeId = null)
            db.serverAccountQueries.insert(account.id, account.displayName, null, null, now, now)
            account
        }
    }

    suspend fun add(name: String): String = withContext(ioContext) {
        val clean = validName(name)
        db.transactionWithResult {
            if (activeAccounts().any { it.displayName.equals(clean, ignoreCase = true) }) {
                throw TimeTrackingException("There is already a company called \"$clean\".")
            }
            val id = newId()
            val now = clock.now().toEpochMilliseconds()
            db.serverAccountQueries.insert(id, clean, null, null, now, now)
            db.invoiceTemplateQueries.insertBlank(id, clean, now)
            id
        }
    }

    suspend fun rename(id: String, name: String) = withContext(ioContext) {
        val clean = validName(name)
        db.transaction {
            if (activeAccounts().any { it.id != id && it.displayName.equals(clean, ignoreCase = true) }) {
                throw TimeTrackingException("There is already a company called \"$clean\".")
            }
            db.serverAccountQueries.rename(clean, clock.now().toEpochMilliseconds(), id)
        }
    }

    /**
     * Removes a company from the app (a tombstone: its rows stay in the database and in backups).
     * The last company can't be removed, nor one with a running timer.
     */
    suspend fun delete(id: String) = withContext(ioContext) {
        db.transaction {
            if (activeAccounts().size <= 1) throw TimeTrackingException("You need at least one company.")
            if (db.timeEntryQueries.selectRunning(id).executeAsList().isNotEmpty()) {
                throw TimeTrackingException("Stop that company's timer first.")
            }
            val now = clock.now().toEpochMilliseconds()
            db.serverAccountQueries.softDelete(now, now, id)
        }
    }

    private fun validName(name: String): String =
        name.trim().ifEmpty { throw TimeTrackingException("Please enter a company name.") }
}
