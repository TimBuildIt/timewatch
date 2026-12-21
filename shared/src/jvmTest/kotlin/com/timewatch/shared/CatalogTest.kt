package com.timewatch.shared

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.timewatch.shared.data.AccountRepository
import com.timewatch.shared.data.CatalogRepository
import com.timewatch.shared.data.TimeEntryRepository
import com.timewatch.shared.data.createTimewatchDatabase
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.RateMode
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
    fun clientRateStaysOffTheRatesList() = runTest {
        val shared = catalog.addRate(account, "", 5000)
        val client = catalog.addClient(account, "Acme")
        catalog.updateClient(account, client, "Acme", shared, clientRate = com.timewatch.shared.data.ClientRateEdit(5000, com.timewatch.shared.model.Overtime(8 * 60, null, 150), useByDefault = true))
        var cat = catalog.observe(account).first()
        val own = cat.clientRate(client)!!
        // Same amount as the shared rate, but a separate rate that only this client offers.
        assertEquals(listOf(shared), cat.activeRates.map { it.id })
        assertEquals(listOf(own.id, shared), cat.ratesFor(client).map { it.id })
        assertEquals(own.id, cat.client(client)!!.defaultRateId)
        assertEquals(own.id, WorkSelection.NONE.withClient(client, cat).rateId)
        assertEquals(8 * 60, own.overtime.dailyMinutes)
        // Adding a shared rate with the same amount doesn't pick up the client's rate.
        assertEquals(shared, catalog.addRate(account, "", 5000))

        // Not used by default: the picked shared rate is the default again; the client rate stays.
        catalog.updateClient(account, client, "Acme", shared, clientRate = com.timewatch.shared.data.ClientRateEdit(6000, useByDefault = false))
        cat = catalog.observe(account).first()
        assertEquals(shared, cat.client(client)!!.defaultRateId)
        assertEquals(6000, cat.clientRate(client)!!.hourlyCents)
        assertEquals(own.id, cat.clientRate(client)!!.id)

        // Removing it.
        catalog.updateClient(account, client, "Acme", null, clientRate = com.timewatch.shared.data.ClientRateEdit(null))
        assertNull(catalog.observe(account).first().clientRate(client))
    }

    @Test
    fun combiningClientsMergesProjectsAndMovesEntries() = runTest {
        val rate = catalog.addRate(account, "Std", 5000)
        val acme = catalog.addClient(account, "Acme")
        val acme2 = catalog.addClient(account, "ACME Inc")
        catalog.updateClient(account, acme2, "ACME Inc", null, clientRate = com.timewatch.shared.data.ClientRateEdit(4000, useByDefault = true))
        val kitchen = catalog.addProject(account, "Kitchen", acme)
        val kitchen2 = catalog.addProject(account, "kitchen", acme2)
        val framing = catalog.addTask(account, "Framing", kitchen2)
        val deck = catalog.addProject(account, "Deck", acme2)
        val e1 = entries.addEntry(account, now - 3.hours, now - 2.hours, "", WorkSelection(acme2, kitchen2, framing, rate))
        val e2 = entries.addEntry(account, now - 2.hours, now - 1.hours, "", WorkSelection(acme2, deck, null, rate))

        catalog.combine(account, com.timewatch.shared.data.CatalogKind.Client, acme, listOf(acme, acme2))
        val cat = catalog.observe(account).first()
        assertEquals(listOf("Acme"), cat.activeClients.map { it.name })
        assertEquals(setOf("Deck", "Kitchen"), cat.projectsFor(acme).map { it.name }.toSet())
        val newFraming = cat.tasksFor(kitchen).single { it.projectId == kitchen }
        assertEquals("Framing", newFraming.name)
        val byId = entries.observeRange(account, everything).first().associateBy { it.id }
        assertEquals(com.timewatch.shared.model.WorkSelection(acme, kitchen, newFraming.id, rate), byId.getValue(e1).work)
        assertEquals(acme, byId.getValue(e2).work.clientId)
        assertEquals(5000, byId.getValue(e2).hourlyRateCents) // rates and amounts stay
        // Acme had no client rate, so it takes ACME Inc's, and as its default.
        assertEquals(4000, cat.clientRate(acme)!!.hourlyCents)
        assertEquals(cat.clientRate(acme)!!.id, cat.client(acme)!!.defaultRateId)
    }

    @Test
    fun combiningProjectsAddsTheirTasksTogether() = runTest {
        val acme = catalog.addClient(account, "Acme")
        val p1 = catalog.addProject(account, "Project 1", acme)
        val p2 = catalog.addProject(account, "Project 2", acme)
        val framing1 = catalog.addTask(account, "Framing", p1)
        catalog.addTask(account, "Roofing", p1)
        val framing2 = catalog.addTask(account, "Framing", p2)
        val trim = catalog.addTask(account, "Trim", p2)
        val e1 = entries.addEntry(account, now - 3.hours, now - 2.hours, "", WorkSelection(acme, p2, framing2, null))
        val e2 = entries.addEntry(account, now - 2.hours, now - 1.hours, "", WorkSelection(acme, p2, trim, null))

        catalog.combine(account, com.timewatch.shared.data.CatalogKind.Project, p1, listOf(p1, p2))
        val cat = catalog.observe(account).first()
        assertEquals(listOf("Project 1"), cat.projectsFor(acme).map { it.name })
        assertEquals(listOf("Framing", "Roofing", "Trim"), cat.tasksFor(p1).filter { it.projectId == p1 }.map { it.name }.sorted())
        val byId = entries.observeRange(account, everything).first().associateBy { it.id }
        assertEquals(framing1, byId.getValue(e1).work.taskId) // same-named task: one Framing
        assertEquals("Trim", cat.task(byId.getValue(e2).work.taskId)!!.name)
        assertEquals(p1, byId.getValue(e2).work.projectId)
    }

    @Test
    fun itemRatesKeepBothChoicesAndTheMostSpecificWins() = runTest {
        val std = catalog.addRate(account, "Std", 5000)
        val acme = catalog.addClient(account, "Acme")
        val kitchen = catalog.addProject(account, "Kitchen", acme)
        val framing = catalog.addTask(account, "Framing", kitchen)
        val trim = catalog.addTask(account, "Trim", kitchen)
        val k = com.timewatch.shared.data.CatalogKind.Client
        val p = com.timewatch.shared.data.CatalogKind.Project
        val t = com.timewatch.shared.data.CatalogKind.Task
        // Client: own rate set, but the list rate is chosen; both are kept.
        catalog.setItemRate(account, k, acme, com.timewatch.shared.data.ItemRateEdit(RateMode.List, std, 4000))
        var cat = catalog.observe(account).first()
        assertEquals(std, cat.client(acme)!!.defaultRateId)
        assertEquals(4000, cat.clientRate(acme)!!.hourlyCents)
        // Switching to Own uses the kept own rate; the list choice stays remembered.
        catalog.setItemRate(account, k, acme, com.timewatch.shared.data.ItemRateEdit(RateMode.Own, std, 4000))
        cat = catalog.observe(account).first()
        assertEquals(cat.clientRate(acme)!!.id, cat.client(acme)!!.defaultRateId)
        assertEquals(std, cat.client(acme)!!.listRateId)
        // Off: no default, nothing lost.
        catalog.setItemRate(account, k, acme, com.timewatch.shared.data.ItemRateEdit(RateMode.Off, std, 4000))
        cat = catalog.observe(account).first()
        assertEquals(null, cat.client(acme)!!.defaultRateId)
        assertEquals(4000, cat.clientRate(acme)!!.hourlyCents)
        catalog.setItemRate(account, k, acme, com.timewatch.shared.data.ItemRateEdit(RateMode.Own, std, 4000))
        // Project and task own rates; the task wins, then the project, then the client.
        catalog.setItemRate(account, p, kitchen, com.timewatch.shared.data.ItemRateEdit(RateMode.Own, null, 6000))
        catalog.setItemRate(account, t, framing, com.timewatch.shared.data.ItemRateEdit(RateMode.Own, null, 7000))
        cat = catalog.observe(account).first()
        assertEquals(6000, cat.projectRate(kitchen)!!.hourlyCents)
        assertEquals(cat.taskRate(framing)!!.id, cat.defaultRateFor(acme, kitchen, framing))
        assertEquals(cat.projectRate(kitchen)!!.id, cat.defaultRateFor(acme, kitchen, trim))
        assertEquals(cat.clientRate(acme)!!.id, cat.defaultRateFor(acme, null, null))
        val work = WorkSelection().withClient(acme, cat).withProject(kitchen, cat).withTask(framing, cat)
        assertEquals(cat.taskRate(framing)!!.id, work.rateId)
        assertEquals(cat.projectRate(kitchen)!!.id, WorkSelection().withClient(acme, cat).withProject(kitchen, cat).withTask(trim, cat).rateId)
        // Own rates are not on the rates list, but are offered for that work.
        assertEquals(listOf(std), cat.activeRates.map { it.id })
        assertEquals(4, cat.ratesFor(acme, kitchen, framing).size)
        assertEquals("Task rate", cat.taskRate(framing)!!.label("\$").substringBefore(" ·"))
    }

    @Test
    fun applyingAnItemRateReachesEverythingUnderItByStatus() = runTest {
        val acme = catalog.addClient(account, "Acme")
        val kitchen = catalog.addProject(account, "Kitchen", acme)
        val framing = catalog.addTask(account, "Framing", kitchen)
        val e1 = entries.addEntry(account, now - 5.hours, now - 4.hours, "", WorkSelection(acme, kitchen, framing, null))
        val e2 = entries.addEntry(account, now - 4.hours, now - 3.hours, "", WorkSelection(acme, null, null, null))
        val e3 = entries.addEntry(account, now - 3.hours, now - 2.hours, "", WorkSelection(acme, kitchen, null, null))
        entries.setBillingStatus(listOf(e3), BillingStatus.Invoiced)
        catalog.setItemRate(account, com.timewatch.shared.data.CatalogKind.Client, acme, com.timewatch.shared.data.ItemRateEdit(RateMode.Own, null, 3000))
        catalog.applyItemRate(account, com.timewatch.shared.data.CatalogKind.Client, acme, com.timewatch.shared.data.ApplyRateTo.Uninvoiced)
        var byId = entries.observeRange(account, everything).first().associateBy { it.id }
        assertEquals(3000, byId.getValue(e1).hourlyRateCents) // in a task under the client
        assertEquals(3000, byId.getValue(e2).hourlyRateCents)
        assertEquals(null, byId.getValue(e3).hourlyRateCents) // invoiced: left alone
        catalog.applyItemRate(account, com.timewatch.shared.data.CatalogKind.Project, kitchen, com.timewatch.shared.data.ApplyRateTo.Invoiced)
        byId = entries.observeRange(account, everything).first().associateBy { it.id }
        assertEquals(3000, byId.getValue(e3).hourlyRateCents) // project has no rate: the client's is used
    }

    @Test
    fun convertingMovesLevelsUpAndDown() = runTest {
        val acme = catalog.addClient(account, "Acme")
        val kitchen = catalog.addProject(account, "Kitchen", acme)
        val framing = catalog.addTask(account, "Framing", kitchen)
        val e1 = entries.addEntry(account, now - 3.hours, now - 2.hours, "", WorkSelection(acme, kitchen, framing, null))
        val e2 = entries.addEntry(account, now - 2.hours, now - 1.hours, "", WorkSelection(acme, kitchen, null, null))
        val bob = catalog.addClient(account, "Bob")
        val house = catalog.addProject(account, "House", bob)

        // Project → task of Bob's House: its own task is kept in the name.
        catalog.convert(account, com.timewatch.shared.data.CatalogKind.Project, listOf(kitchen), com.timewatch.shared.data.CatalogKind.Task, house)
        var cat = catalog.observe(account).first()
        assertEquals(setOf("Kitchen", "Kitchen – Framing"), cat.tasksFor(house).map { it.name }.toSet())
        assertEquals(emptyList(), cat.projectsFor(acme))
        var byId = entries.observeRange(account, everything).first().associateBy { it.id }
        assertEquals(bob, byId.getValue(e1).work.clientId)
        assertEquals("Kitchen – Framing", cat.task(byId.getValue(e1).work.taskId)!!.name)
        assertEquals("Kitchen", cat.task(byId.getValue(e2).work.taskId)!!.name)

        // That task → its own client: everything moves up.
        val task = byId.getValue(e1).work.taskId!!
        catalog.convert(account, com.timewatch.shared.data.CatalogKind.Task, listOf(task), com.timewatch.shared.data.CatalogKind.Client, null)
        cat = catalog.observe(account).first()
        val newClient = cat.activeClients.single { it.name == "Kitchen – Framing" }
        byId = entries.observeRange(account, everything).first().associateBy { it.id }
        assertEquals(WorkSelection(newClient.id, null, null, null), byId.getValue(e1).work)

        // Archiving.
        catalog.setArchived(com.timewatch.shared.data.CatalogKind.Client, listOf(bob), true)
        assertEquals(true, catalog.observe(account).first().client(bob)!!.archived)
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
    fun tasksBelongToProjectsAndPickingOneSetsTheProject() = runTest {
        val client = catalog.addClient(account, "Acme")
        val kitchen = catalog.addProject(account, "Kitchen", client)
        val bath = catalog.addProject(account, "Bath", client)
        val framing = catalog.addTask(account, "Framing", kitchen)
        assertEquals(framing, catalog.addTask(account, "framing", kitchen))
        val bathFraming = catalog.addTask(account, "Framing", bath)
        assert(framing != bathFraming)
        val cat = catalog.observe(account).first()
        assertEquals(listOf(framing), cat.tasksFor(kitchen).map { it.id })
        assertEquals(WorkSelection(client, kitchen, framing, null), WorkSelection.NONE.withTask(framing, cat))
        // Switching project drops a task of the old project.
        assertNull(WorkSelection.NONE.withTask(framing, cat).withProject(bath, cat).taskId)
        // Deleting the project removes its tasks from the pickers.
        catalog.deleteProject(kitchen)
        assertEquals(emptyList(), catalog.observe(account).first().tasksFor(kitchen).filter { it.projectId == kitchen })
    }

    @Test
    fun billingStatusIsSaved() = runTest {
        val id = entries.addEntry(account, now - 2.hours, now - 1.hours, "")
        entries.setBillingStatus(listOf(id), BillingStatus.Invoiced)
        assertEquals(BillingStatus.Invoiced, entries.observeRange(account, everything).first().single().billingStatus)
    }

    @Test
    fun migratesVersion2DatabaseWithoutLosingData() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        val v2 = javaClass.getResource("/schema_v2.sql")!!.readText()
        v2.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { driver.execute(null, it, 0) }
        driver.execute(null, "INSERT INTO server_account VALUES ('a','This device',NULL,NULL,0,0,NULL)", 0)
        driver.execute(null, "INSERT INTO rate (id, account_id, name, hourly_cents, created_at, updated_at) VALUES ('r','a','Std',7500,0,0)", 0)
        driver.execute(null, "INSERT INTO task (id, account_id, name, created_at, updated_at) VALUES ('t','a','Travel',0,0)", 0)
        driver.execute(null, "INSERT INTO time_entry (id, account_id, start_at, end_at, note, created_at, updated_at, rate_id, hourly_rate_cents) VALUES ('e','a',1000,3601000,'old',0,0,'r',7500)", 0)

        TimewatchDatabase.Schema.migrate(driver, 2, TimewatchDatabase.Schema.version)

        val db = TimewatchDatabase(driver)
        val entry = db.timeEntryQueries.selectById("e").executeAsOne()
        assertEquals(7500, entry.hourly_rate_cents)
        assertEquals("unbilled", entry.billing_status)
        // v4: the rate's overtime rule is copied onto existing entries.
        assertEquals(150, entry.overtime_percent)
        assertEquals(0, entry.break_minutes)
        assertNull(db.taskQueries.selectAll("a").executeAsOne().project_id)
        assertEquals(150, db.rateQueries.selectById("r").executeAsOne().overtime_percent)
        assertSameColumnsAsFreshInstall(driver)
    }

    @Test
    fun paidInvoicesGetAPaymentWhenMigrated() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        val v2 = javaClass.getResource("/schema_v2.sql")!!.readText()
        v2.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { driver.execute(null, it, 0) }
        TimewatchDatabase.Schema.migrate(driver, 2, 10)
        driver.execute(null, "INSERT INTO server_account VALUES ('a','This device',NULL,NULL,0,0,NULL)", 0)
        driver.execute(null, "INSERT INTO invoice (id, account_id, number, issued_on, total_cents, status, check_number, paid_note, paid_on, created_at, updated_at) " +
            "VALUES ('p','a','INV-1','2026-12-01',12345,'paid','88','call first','2026-12-09',0,5)", 0)
        driver.execute(null, "INSERT INTO invoice (id, account_id, number, issued_on, total_cents, status, created_at, updated_at) " +
            "VALUES ('u','a','INV-2','2026-12-02',500,'invoiced',0,0)", 0)

        TimewatchDatabase.Schema.migrate(driver, 10, TimewatchDatabase.Schema.version)

        val db = TimewatchDatabase(driver)
        val payment = db.invoicePaymentQueries.selectForInvoice("p").executeAsOne()
        assertEquals(12345, payment.amount_cents)
        assertEquals("2026-12-09", payment.paid_on)
        assertEquals("88", payment.check_number)
        assertEquals(36, payment.id.length)
        assertEquals("call first", db.invoiceQueries.selectById("p").executeAsOne().note)
        assertEquals(0, db.invoicePaymentQueries.selectForInvoice("u").executeAsList().size)
        assertSameColumnsAsFreshInstall(driver)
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
        db.timeEntryQueries.updateWork("c", null, null, null, null, null, null, null, 1, "e")
        assertEquals("c", db.timeEntryQueries.selectById("e").executeAsOne().client_id)

        assertSameColumnsAsFreshInstall(driver)
    }

    // Migrated schema must match a fresh install, column for column.
    private fun assertSameColumnsAsFreshInstall(driver: JdbcSqliteDriver) {
        val fresh = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        TimewatchDatabase.Schema.create(fresh)
        for (table in listOf("server_account", "time_entry", "time_pause", "client", "project", "task", "rate", "invoice", "mileage_rate", "tax_rate", "invoice_item", "invoice_payment")) {
            assertEquals(columns(fresh, table), columns(driver, table), "columns of $table")
        }
    }

    private fun columns(driver: JdbcSqliteDriver, table: String): List<String> =
        driver.executeQuery(null, "PRAGMA table_info($table)", { cursor ->
            val out = mutableListOf<String>()
            while (cursor.next().value) out += "${cursor.getString(1)} ${cursor.getString(2)} ${cursor.getLong(3)} ${cursor.getString(4)}"
            app.cash.sqldelight.db.QueryResult.Value(out.sorted())
        }, 0).value
}
