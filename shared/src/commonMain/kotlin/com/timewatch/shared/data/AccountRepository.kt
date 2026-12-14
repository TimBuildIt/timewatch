package com.timewatch.shared.data

import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.ServerAccount
import kotlinx.datetime.Clock
import kotlin.uuid.Uuid

class AccountRepository(
    private val db: TimewatchDatabase,
    private val clock: Clock = Clock.System,
    private val newId: () -> String = { Uuid.random().toString() },
) {
    fun activeAccounts(): List<ServerAccount> =
        db.serverAccountQueries.selectActive().executeAsList().map {
            ServerAccount(it.id, it.display_name, it.server_url, it.employee_id)
        }

    /**
     * Until server accounts can be added, all entries belong to a single local-only account.
     * When the user later connects this device to a company server, this account is the one
     * that gets linked, so no existing entries need to move.
     */
    fun ensureDefaultAccount(): ServerAccount = db.transactionWithResult {
        activeAccounts().firstOrNull() ?: run {
            val now = clock.now().toEpochMilliseconds()
            val account = ServerAccount(newId(), "This device", serverUrl = null, employeeId = null)
            db.serverAccountQueries.insert(account.id, account.displayName, null, null, now, now)
            account
        }
    }
}
