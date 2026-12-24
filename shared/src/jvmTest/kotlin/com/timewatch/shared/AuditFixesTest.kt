package com.timewatch.shared

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.timewatch.shared.data.AccountRepository
import com.timewatch.shared.data.CatalogKind
import com.timewatch.shared.data.CatalogRepository
import com.timewatch.shared.data.InvoiceRepository
import com.timewatch.shared.data.ItemRateEdit
import com.timewatch.shared.data.TimeEntryRepository
import com.timewatch.shared.data.createTimewatchDatabase
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.Overtime
import com.timewatch.shared.model.RateMode
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.model.nextInvoiceNumber
import com.timewatch.shared.pay.Timesheet
import com.timewatch.shared.report.ReportBuilder
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.TimeRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

/** Problems found in the audit before 1.1.1. */
class AuditFixesTest {
    private var now = Instant.parse("2026-12-14T18:00:00Z")
    private val clock = object : Clock { override fun now() = this@AuditFixesTest.now }
    private val db = createTimewatchDatabase(JdbcSqliteDriver.IN_MEMORY)
    private val catalog = CatalogRepository(db, clock)
    private val entries = TimeEntryRepository(db, clock)
    private val invoices = InvoiceRepository(db, entries, clock)
    private val account = AccountRepository(db, clock).ensureDefaultAccount().id
    private val everything = TimeRange(Instant.parse("2020-01-01T00:00:00Z"), Instant.parse("2030-01-01T00:00:00Z"))
    private val periods = Periods(TimeZone.UTC)

    private suspend fun all() = entries.observeRange(account, everything).first()
    private suspend fun cat() = catalog.observe(account).first()
    private suspend fun sheet() = Timesheet(all(), periods, now)
    private fun own(cents: Long) = ItemRateEdit(RateMode.Own, null, cents)

    @Test
    fun aPlannedEntryDoesNotStopPunchingIn() = runTest {
        entries.addEntry(account, now + 20.hours, now + 22.hours, "planned")
        entries.punchIn(account)
        assertNotNull(entries.running(account))
    }

    @Test
    fun punchingOutWorksWhenTheStartWasMovedPastTheBreak() = runTest {
        now = Instant.parse("2026-12-14T08:00:00Z")
        val id = entries.punchIn(account)
        now += 1.hours
        entries.startPause(account)
        now += 3.hours
        entries.updateEntry(id, now - 1.hours, null, "", WorkSelection.NONE)
        entries.punchOut(account)
        assertEquals(now - 1.hours, entries.entry(id)!!.end)
    }

    @Test
    fun anEntryMarkedPaidWhileRunningIsLockedWhenItStops() = runTest {
        val rate = catalog.addRate(account, "", 10000)
        val id = entries.punchIn(account, now - 1.hours, WorkSelection(rateId = rate))
        entries.setBillingStatus(listOf(id), BillingStatus.Paid)
        now += 5.hours
        assertEquals(60000, sheet().entryAmount(id))
        entries.punchOut(account)
        assertEquals(60000, entries.entry(id)!!.lockedAmountCents)
    }

    @Test
    fun anInvoiceCountsAnOvernightEntryInFullOnTheDayItStarts() = runTest {
        val rate = catalog.addRate(account, "", 10000)
        val start = Instant.parse("2026-12-10T20:00:00Z")
        entries.addEntry(account, start, start + 8.hours, "", WorkSelection(rateId = rate))
        val day = LocalDate(2026, 12, 10)
        val invoice = ReportBuilder.build(sheet(), day, day, Catalog(), wholeEntries = true)
        assertEquals(80000, invoice.totalAmountCents)
        assertEquals(8.hours, invoice.total)
        assertEquals(invoice.totalAmountCents, invoice.rows.sumOf { it.amountCents ?: 0 })
        // It isn't also offered on the next day's invoice.
        val next = LocalDate(2026, 12, 11)
        assertTrue(ReportBuilder.build(sheet(), next, next, Catalog(), wholeEntries = true).rows.isEmpty())
    }

    @Test
    fun leavingOutTheRunningEntryLeavesOutItsPayAndKeepsWeeklyOvertime() = runTest {
        val rate = catalog.addRate(account, "", 10000, Overtime(null, 600))
        val monday = Instant.parse("2026-12-14T00:00:00Z")
        entries.addEntry(account, monday, monday + 8.hours, "", WorkSelection(rateId = rate))
        val second = entries.addEntry(account, monday + 8.hours, monday + 16.hours, "", WorkSelection(rateId = rate))
        entries.punchIn(account, now - 1.hours, WorkSelection(rateId = rate))
        val day = LocalDate(2026, 12, 14)
        val finished = ReportBuilder.build(sheet(), day, day, Catalog(), wholeEntries = true) { it.end != null }
        assertEquals(80000 + 110000, finished.totalAmountCents)
        // One entry on its own still has the overtime the rest of its week gives it.
        assertEquals(110000, ReportBuilder.build(sheet(), day, day, Catalog(), wholeEntries = true) { it.id == second }.totalAmountCents)
    }

    @Test
    fun wipeWorksWithRatesSetOnProjectsAndTasks() = runTest {
        val client = catalog.addClient(account, "Acme")
        val project = catalog.addProject(account, "Kitchen", client)
        val task = catalog.addTask(account, "Trim", project)
        catalog.setItemRate(account, CatalogKind.Client, client, own(5000))
        catalog.setItemRate(account, CatalogKind.Project, project, own(9000))
        catalog.setItemRate(account, CatalogKind.Task, task, own(7000))
        entries.addEntry(account, now - 2.hours, now, "", WorkSelection(client, project, task))
        db.wipeQueries.wipeAll()
        assertTrue(cat().clients.isEmpty() && cat().projects.isEmpty() && cat().tasks.isEmpty() && all().isEmpty())
    }

    @Test
    fun aListRateIsAddedEvenWhenAProjectHasTheSameOwnRate() = runTest {
        val project = catalog.addProject(account, "Kitchen", null)
        catalog.setItemRate(account, CatalogKind.Project, project, own(9000))
        val id = catalog.addRate(account, "", 9000)
        assertEquals(listOf(id), cat().activeRates.map { it.id })
    }

    @Test
    fun combiningClientsKeepsRatesAndArchivedState() = runTest {
        val keep = catalog.addClient(account, "Keep")
        val gone = catalog.addClient(account, "Gone")
        val project = catalog.addProject(account, "Kitchen", gone)
        val task = catalog.addTask(account, "Trim", project)
        val list = catalog.addRate(account, "Std", 4000)
        catalog.setItemRate(account, CatalogKind.Client, gone, own(5000))
        catalog.setItemRate(account, CatalogKind.Project, project, own(9000))
        catalog.setItemRate(account, CatalogKind.Task, task, ItemRateEdit(RateMode.List, list, null))
        catalog.setArchived(CatalogKind.Project, listOf(project), true)
        catalog.combine(account, CatalogKind.Client, keep, listOf(keep, gone))
        val c = cat()
        val moved = c.activeProjects.single()
        assertEquals(RateMode.Own, moved.rateMode)
        assertEquals(9000, c.rate(moved.defaultRateId)!!.hourlyCents)
        assertEquals(9000, c.projectRate(moved.id)!!.hourlyCents)
        assertTrue(moved.archived)
        val movedTask = c.activeTasks.single()
        assertEquals(RateMode.List to list, movedTask.rateMode to movedTask.listRateId)
        assertEquals(5000, c.rate(c.client(keep)!!.defaultRateId)!!.hourlyCents)
        assertTrue(c.client(keep)!!.rateMode != RateMode.Off)
    }

    @Test
    fun combiningIntoAnItemThatHasItsOwnRateKeepsThatRate() = runTest {
        val a = catalog.addClient(account, "A")
        val b = catalog.addClient(account, "B")
        val mine = catalog.addProject(account, "Kitchen", a)
        val theirs = catalog.addProject(account, "Kitchen", b)
        catalog.setItemRate(account, CatalogKind.Project, mine, own(6000))
        catalog.setItemRate(account, CatalogKind.Project, theirs, own(9000))
        catalog.combine(account, CatalogKind.Client, a, listOf(a, b))
        val c = cat()
        assertEquals(6000, c.rate(c.activeProjects.single().defaultRateId)!!.hourlyCents)
    }

    @Test
    fun aClientMadeIntoAProjectTakesItsRateAlongAndLeavesTheParentAlone() = runTest {
        val parent = catalog.addClient(account, "Parent")
        val client = catalog.addClient(account, "Kitchen")
        catalog.setItemRate(account, CatalogKind.Client, client, own(5000))
        catalog.convert(account, CatalogKind.Client, listOf(client), CatalogKind.Project, parent)
        val c = cat()
        assertEquals(5000, c.rate(c.activeProjects.single().defaultRateId)!!.hourlyCents)
        assertNull(c.client(parent)!!.defaultRateId)
    }

    @Test
    fun workOnSomethingDeletedIsDropped() = runTest {
        val client = catalog.addClient(account, "Acme")
        val project = catalog.addProject(account, "Kitchen", client)
        val work = WorkSelection(client, project)
        assertEquals(work, cat().withoutDeleted(work))
        catalog.deleteProject(project)
        assertEquals(WorkSelection(client), cat().withoutDeleted(work))
        catalog.deleteClient(account, client)
        assertEquals(WorkSelection.NONE, cat().withoutDeleted(work))
    }

    @Test
    fun invoicesKeepTheirTimeAmountAndPaymentTextIsSearchable() = runTest {
        val rate = catalog.addRate(account, "", 10000)
        val id = entries.addEntry(account, now - 2.hours, now, "", WorkSelection(rateId = rate))
        val day = LocalDate(2026, 12, 14)
        val invoice = invoices.create(account, null, "1", day, day, day, listOf(id), 2.hours, 20000, true, true)
        entries.updateEntry(id, now - 5.hours, now, "", WorkSelection(rateId = rate))
        assertEquals(20000, invoices.get(invoice)!!.timeCents)
        invoices.addPayment(invoice, 100, day, "4411", "deposit")
        assertTrue(invoices.observe(account).first().single().paymentText.contains("4411"))
    }

    @Test
    fun longInvoiceNumbersStillCountUp() {
        assertEquals("20261214000000000002", nextInvoiceNumber(listOf("20261214000000000001")))
        assertEquals("INV-0010", nextInvoiceNumber(listOf("INV-0009", "INV-0002")))
        assertEquals("INV-1000", nextInvoiceNumber(listOf("INV-999")))
        assertEquals("A-200", nextInvoiceNumber(listOf("A-199")))
    }
}
