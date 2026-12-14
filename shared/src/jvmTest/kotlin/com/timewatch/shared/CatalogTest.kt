package com.timewatch.shared

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.timewatch.shared.data.AccountRepository
import com.timewatch.shared.data.CatalogRepository
import com.timewatch.shared.data.TimeEntryRepository
import com.timewatch.shared.data.createTimewatchDatabase
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.money.RateInput
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.money.parseMoneyToCents
import com.timewatch.shared.time.TimeRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class CatalogTest {
    private val now = Instant.parse("2026-12-14T18:00:00Z")
    private val clock = object : Clock { override fun now() = now }
    private val db = createTimewatchDatabase(JdbcSqliteDriver.IN_MEMORY)
    private val catalog = CatalogRepository(db, clock)
    private val entries = TimeEntryRepository(db, clock)
    private val account = AccountRepository(db, clock).ensureDefaultAccount().id
    private val everything = TimeRange(Instant.parse("2020-01-01T00:00:00Z"), Instant.parse("2030-01-01T00:00:00Z"))

    @Test
    fun addingSameNameReturnsExisting() = runTest {
        val a = catalog.addClient(account, "Acme")
        val b = catalog.addClient(account, "  acme ")
        assertEquals(a, b)
        assertEquals(1, catalog.observe(account).first().activeClients.size)
    }

    @Test
    fun projectSelectionPullsClientAndDefaultRate() = runTest {
        val rate = catalog.addRate(account, "Standard", 7500)
        val premium = catalog.addRate(account, "Premium", 9500)
        val client = catalog.addClient(account, "Acme", defaultRateId = rate)
        val project = catalog.addProject(account, "Kitchen", client, defaultRateId = premium)
        val other = catalog.addClient(account, "Other")
        val cat = catalog.observe(account).first()

        val picked = WorkSelection.NONE.withProject(project, cat)
        assertEquals(WorkSelection(client, project, null, premium), picked)
        // Switching to another client drops the project; rate stays when that client has no default.
        assertEquals(WorkSelection(other, null, null, premium), picked.withClient(other, cat))
        assertEquals(rate, WorkSelection.NONE.withClient(client, cat).rateId)
    }

    @Test
    fun entryKeepsRateSnapshotWhenRateChanges() = runTest {
        val rate = catalog.addRate(account, "Std", 6000)
        val id = entries.addEntry(account, now - 2.hours, now - 30.minutes, "", WorkSelection(rateId = rate))
        catalog.updateRate(rate, "Std", 9000)
        val e = entries.observeRange(account, everything).first().single()
        assertEquals(6000, e.hourlyRateCents)
        assertEquals(9000, e.amountWithin(everything, now)) // 1.5 h × $60
        // Editing the entry without changing the rate keeps the snapshot.
        entries.updateEntry(id, e.start, e.end, "edited", e.work)
        assertEquals(6000, entries.observeRange(account, everything).first().single().hourlyRateCents)
    }

    @Test
    fun runningEntryWorkCanChange() = runTest {
        val client = catalog.addClient(account, "Acme")
        entries.punchIn(account, now - 1.hours)
        entries.updateRunningWork(account, WorkSelection(clientId = client))
        assertEquals(client, entries.running(account)!!.work.clientId)
    }

    @Test
    fun money() {
        assertEquals("$1,234.50", formatMoney(123450, "$"))
        assertEquals(7550, parseMoneyToCents("$75.5"))
        assertNull(parseMoneyToCents("abc"))
        assertEquals(RateInput("Overtime", 11000), RateInput.parse("Overtime 110"))
        assertEquals(RateInput("", 8500), RateInput.parse("85"))
        assertNull(RateInput.parse("Overtime"))
    }

    @Test
    fun migratesVersion1DatabaseWithoutLosingEntries() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        val v1 = javaClass.getResource("/schema_v1.sql")!!.readText()
        v1.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { driver.execute(null, it, 0) }
        driver.execute(null, "INSERT INTO server_account VALUES ('a','This device',NULL,NULL,0,0,NULL)", 0)
        driver.execute(null, "INSERT INTO time_entry (id, account_id, start_at, end_at, note, created_at, updated_at) VALUES ('e','a',1000,3601000,'old',0,0)", 0)

        TimewatchDatabase.Schema.migrate(driver, 1, TimewatchDatabase.Schema.version)

        val db = TimewatchDatabase(driver)
        val entry = db.timeEntryQueries.selectById("e").executeAsOne()
        assertEquals("old", entry.note)
        assertNull(entry.client_id)
        db.clientQueries.insert("c", "a", "Acme", null, 0, 0)
        db.timeEntryQueries.updateWork("c", null, null, null, null, 1, "e")
        assertEquals("c", db.timeEntryQueries.selectById("e").executeAsOne().client_id)

        // Migrated schema must match a fresh install, column for column.
        val fresh = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        TimewatchDatabase.Schema.create(fresh)
        for (table in listOf("server_account", "time_entry", "time_pause", "client", "project", "task", "rate")) {
            assertEquals(columns(fresh, table), columns(driver, table), "columns of $table")
        }
    }

    private fun columns(driver: JdbcSqliteDriver, table: String): List<String> =
        driver.executeQuery(null, "PRAGMA table_info($table)", { cursor ->
            val out = mutableListOf<String>()
            while (cursor.next().value) out += "${cursor.getString(1)} ${cursor.getString(2)} ${cursor.getLong(3)}"
            app.cash.sqldelight.db.QueryResult.Value(out.sorted())
        }, 0).value
}
