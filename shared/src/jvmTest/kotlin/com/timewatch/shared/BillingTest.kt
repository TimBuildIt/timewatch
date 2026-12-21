package com.timewatch.shared

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.timewatch.shared.data.AccountRepository
import com.timewatch.shared.data.BulkEdit
import com.timewatch.shared.data.CatalogRepository
import com.timewatch.shared.data.Change
import com.timewatch.shared.data.InvoiceRepository
import com.timewatch.shared.data.Mileage
import com.timewatch.shared.data.TimeEntryRepository
import com.timewatch.shared.data.createTimewatchDatabase
import com.timewatch.shared.importer.TimetrackerBackup
import com.timewatch.shared.importer.TimetrackerImporter
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.InvoiceExtras
import com.timewatch.shared.model.InvoiceItem
import com.timewatch.shared.model.Overtime
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.model.nextInvoiceNumber
import com.timewatch.shared.pay.Timesheet
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.TimeRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import com.timewatch.shared.report.groups
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class BillingTest {
    private val now = Instant.parse("2026-12-14T18:00:00Z")
    private val clock = object : Clock { override fun now() = now }
    private val db = createTimewatchDatabase(JdbcSqliteDriver.IN_MEMORY)
    private val catalog = CatalogRepository(db, clock)
    private val entries = TimeEntryRepository(db, clock)
    private val invoices = InvoiceRepository(db, entries, clock)
    private val account = AccountRepository(db, clock).ensureDefaultAccount().id
    private val everything = TimeRange(Instant.parse("2020-01-01T00:00:00Z"), Instant.parse("2030-01-01T00:00:00Z"))
    private val periods = Periods(TimeZone.UTC)

    private suspend fun all() = entries.observeRange(account, everything).first()
    private suspend fun amount(id: String) = Timesheet(all(), periods, now).entryAmount(id)

    @Test
    fun rateChangeOnlyAffectsNewWorkUnlessApplied() = runTest {
        val rate = catalog.addRate(account, "Std", 2000)
        val old = entries.addEntry(account, now - 10.hours, now - 8.hours, "", WorkSelection(rateId = rate))
        catalog.updateRate(rate, "Std", 3000, Overtime(dailyMinutes = 60, weeklyMinutes = null))
        assertEquals(4000, amount(old)) // still 2 h × $20, no overtime
        val new = entries.addEntry(account, now - 4.hours, now - 2.hours, "", WorkSelection(rateId = rate))
        assertEquals(3000 + 4500, amount(new)) // 1 h regular + 1 h at 150%

        catalog.updateRate(rate, "Std", 3000, Overtime.NONE, applyToExisting = true)
        assertEquals(6000, amount(old))
    }

    @Test
    fun mileageIsBilledAndOnlyNewWorkGetsRateChanges() = runTest {
        val rate = catalog.addRate(account, "Std", 2000)
        val irs = catalog.addMileageRate(account, "IRS", 725) // 72.5 cents a mile
        val id = entries.addEntry(account, now - 2.hours, now, "", WorkSelection(rateId = rate), mileage = Mileage(125, irs))
        assertEquals(4000 + 906, amount(id)) // 12.5 mi × 72.5¢ = $9.0625 → $9.06

        catalog.updateMileageRate(irs, "IRS", 1000)
        assertEquals(4906, amount(id))
        val paid = entries.addEntry(account, now - 6.hours, now - 5.hours, "", mileage = Mileage(10, irs), status = BillingStatus.Paid)
        assertEquals(100, amount(paid))

        catalog.updateMileageRate(irs, "IRS", 2000, applyToExisting = true)
        assertEquals(4000 + 2500, amount(id))
        assertEquals(100, amount(paid)) // paid entries never change
        assertEquals(1, entries.unpaidCountForMileageRate(irs))

        // Editing other fields keeps the miles.
        entries.updateEntry(id, now - 2.hours, now, "changed", WorkSelection(rateId = rate))
        assertEquals(125, all().first { it.id == id }.mileageTenths)
    }

    @Test
    fun paymentsAddUpBeforeTheInvoiceIsPaid() = runTest {
        val rate = catalog.addRate(account, "Std", 2000)
        val e = entries.addEntry(account, now - 2.hours, now, "", WorkSelection(rateId = rate))
        val inv = invoices.create(account, null, "INV-1", LocalDate(2026, 12, 14), null, null, listOf(e), 2.hours, 4000, true, true, note = " net 30 ")
        assertEquals("net 30", invoices.get(inv)!!.note)

        invoices.addPayment(inv, 1500, LocalDate(2026, 12, 20), "1042", "first half")
        var i = invoices.observe(account).first().single()
        assertEquals(false, i.paid)
        assertEquals(true, i.partlyPaid)
        assertEquals(2500, i.dueCents)
        assertEquals(BillingStatus.Invoiced, all().single().billingStatus)

        invoices.addPayment(inv, 2500, LocalDate(2026, 12, 22), note = "rest")
        i = invoices.observe(account).first().single()
        assertEquals(true, i.paid)
        assertEquals(0, i.dueCents)
        assertEquals(BillingStatus.Paid, all().single().billingStatus)
        val payments = invoices.observePayments(inv).first()
        assertEquals(listOf("first half", "rest"), payments.map { it.note })
        assertEquals("1042", payments.first().checkNumber)
        assertEquals("net 30", invoices.get(inv)!!.note) // the invoice note is its own

        // Taking a payment away drops it back below the total.
        invoices.deletePayment(payments.last().id)
        assertEquals(false, invoices.get(inv)!!.paid)
        assertEquals(BillingStatus.Invoiced, all().single().billingStatus)
        invoices.updatePayment(payments.first().id, 4000, LocalDate(2026, 12, 20), "1042", "all of it")
        assertEquals(true, invoices.get(inv)!!.paid)

        invoices.clearPayments(inv)
        assertEquals(false, invoices.get(inv)!!.paid)
        invoices.payInFull(inv, LocalDate(2026, 12, 23))
        assertEquals(4000, invoices.observePayments(inv).first().single().amountCents)
        assertEquals(true, invoices.get(inv)!!.paid)
    }

    
    fun editingAnInvoiceChangesItsTotalAndEntries() = runTest {
        val rate = catalog.addRate(account, "Std", 2000)
        val e1 = entries.addEntry(account, now - 10.hours, now - 9.hours, "", WorkSelection(rateId = rate))
        val e2 = entries.addEntry(account, now - 8.hours, now - 7.hours, "", WorkSelection(rateId = rate))
        val inv = invoices.create(account, null, "INV-1", LocalDate(2026, 12, 14), null, null, listOf(e1), 1.hours, 2035, true, true,
            InvoiceExtras(adjustCents = -35))
        assertEquals(2000, invoices.get(inv)!!.totalCents) // rounded down
        assertEquals(-35, invoices.extras(invoices.get(inv)!!, "").adjustCents)
        assertEquals("Discount 1.72%", invoices.extras(invoices.get(inv)!!, "").adjustLabel())
        assertEquals("Discount 10%", InvoiceExtras(timeCents = 5000, adjustCents = -500).adjustLabel())
        assertEquals("Adjustment", InvoiceExtras(timeCents = 5000, adjustCents = 3).adjustLabel())
        invoices.addPayment(inv, 2000, LocalDate(2026, 12, 15))
        assertEquals(true, invoices.get(inv)!!.paid)

        // Adding e2 raises the total, so the invoice is no longer paid in full.
        invoices.update(inv, null, "INV-1b", LocalDate(2026, 12, 16), null, null, listOf(e1, e2), 2.hours, 4000, true, true,
            InvoiceExtras(items = listOf(InvoiceItem("Part", 1000, 500))), com.timewatch.shared.report.ReportGrouping.None, "edited")
        var i = invoices.get(inv)!!
        assertEquals("INV-1b", i.number)
        assertEquals(4500, i.totalCents)
        assertEquals(false, i.paid)
        assertEquals(2500, i.dueCents)
        assertEquals("edited", i.note)
        assertEquals(listOf("Part"), invoices.extras(i, "").items.map { it.description })
        assertEquals(setOf(e1, e2), invoices.entryIds(inv).toSet())
        assertEquals(BillingStatus.Invoiced, all().first { it.id == e2 }.billingStatus)

        // Taking e2 off puts it back to not invoiced.
        invoices.update(inv, null, "INV-1b", LocalDate(2026, 12, 16), null, null, listOf(e1), 1.hours, 2000, true, true,
            InvoiceExtras(), com.timewatch.shared.report.ReportGrouping.None, "edited")
        i = invoices.get(inv)!!
        assertEquals(true, i.paid)
        assertEquals(BillingStatus.Unbilled, all().first { it.id == e2 }.billingStatus)
        assertEquals(null, all().first { it.id == e2 }.invoiceId)
        assertEquals(BillingStatus.Paid, all().first { it.id == e1 }.billingStatus)
        assertEquals(emptyList(), invoices.extras(i, "").items)
    }

    @Test
    fun lineItemsAndTaxAddToTheInvoice() = runTest {
        // 2.5 × $10.00 + 20% markup = $30.00, taxable; 1 × $5.00, not taxable. Tax 6.25% of $30.00 = $1.88 (1.875 rounded).
        val tax = catalog.addTaxRate(account, "Sales", 6250)
        val extras = InvoiceExtras(
            listOf(InvoiceItem("Gravel", 2500, 1000, 20_000, taxable = true), InvoiceItem("Fee", 1000, 500)),
            tax, "Sales", 6250,
        )
        assertEquals(3500, extras.itemsCents)
        assertEquals(188, extras.taxCents)
        val e = entries.addEntry(account, now - 2.hours, now, "")
        val inv = invoices.create(account, null, "INV-1", LocalDate(2026, 12, 14), null, null, listOf(e), 2.hours, 4000, true, true, extras)
        val saved = invoices.observe(account).first().single { it.id == inv }
        assertEquals(4000 + 3500 + 188L, saved.totalCents)
        assertEquals(188, saved.taxCents)
        assertEquals(extras.items, invoices.extras(saved, "Sales").items)

        // A later tax change doesn't touch the saved invoice.
        catalog.updateTaxRate(tax, "Sales", 7000)
        assertEquals(6250L, invoices.observe(account).first().single().taxPercentThousandths)
        // Line items alone can make an invoice.
        invoices.create(account, null, "INV-2", LocalDate(2026, 12, 14), null, null, emptyList(), 0.hours, null, true, true, InvoiceExtras(listOf(InvoiceItem("Part", 1000, 999))))
        assertEquals(999L, invoices.observe(account).first().single { it.number == "INV-2" }.totalCents)
    }

    @Test
    fun taxCanApplyToTheTime() = runTest {
        // 10% on $40.00 of time and a $10.00 taxable item = $5.00.
        val extras = InvoiceExtras(listOf(InvoiceItem("Part", 1000, 1000, taxable = true)), null, "Sales", 10_000, taxOnTime = true)
        assertEquals(100, extras.taxCents)
        assertEquals(500, extras.copy(timeCents = 4000).taxCents)
        val e = entries.addEntry(account, now - 2.hours, now, "")
        val inv = invoices.create(account, null, "INV-9", LocalDate(2026, 12, 14), null, null, listOf(e), 2.hours, 4000, true, true, extras)
        val saved = invoices.observe(account).first().single { it.id == inv }
        assertEquals(500, saved.taxCents)
        assertEquals(4000 + 1000 + 500L, saved.totalCents)
        val back = invoices.extras(saved, "Sales")
        assertEquals(true, back.taxOnTime)
        assertEquals(4000, back.timeCents)
        assertEquals(500, back.taxCents)
    }

    @Test
    fun paidEntriesNeverChange() = runTest {
        val rate = catalog.addRate(account, "Std", 2000)
        val paid = entries.addEntry(account, now - 10.hours, now - 8.hours, "", WorkSelection(rateId = rate))
        entries.setBillingStatus(listOf(paid), BillingStatus.Paid)
        assertEquals(4000, all().single().lockedAmountCents)

        catalog.updateRate(rate, "Std", 5000, Overtime(60, null), applyToExisting = true)
        assertEquals(2000, all().single().hourlyRateCents)
        assertEquals(4000, amount(paid))

        entries.setBillingStatus(listOf(paid), BillingStatus.Invoiced)
        assertNull(all().single().lockedAmountCents)
    }

    @Test
    fun breakMinutesReduceWorkedTime() = runTest {
        val id = entries.addEntry(account, now - 3.hours, now, "", breakMinutes = 30)
        assertEquals(150.minutes, all().single().worked(now))
        entries.updateEntry(id, now - 3.hours, now, "", WorkSelection.NONE, breakMinutes = 45)
        assertEquals(135.minutes, all().single().worked(now))
        assertEquals(45.minutes, all().single().paused(now))
    }

    @Test
    fun bulkEditKeepsWhatIsNotChanged() = runTest {
        val a = catalog.addClient(account, "A")
        val b = catalog.addClient(account, "B")
        val rate = catalog.addRate(account, "Std", 2000)
        val e1 = entries.addEntry(account, now - 10.hours, now - 9.hours, "", WorkSelection(clientId = a))
        val e2 = entries.addEntry(account, now - 8.hours, now - 7.hours, "", WorkSelection(clientId = b))
        entries.bulkEdit(listOf(e1, e2), BulkEdit(rateId = Change.Set(rate), status = Change.Set(BillingStatus.Invoiced)))
        val byId = all().associateBy { it.id }
        assertEquals(a, byId.getValue(e1).work.clientId)
        assertEquals(b, byId.getValue(e2).work.clientId)
        assertEquals(rate, byId.getValue(e2).work.rateId)
        assertEquals(2000, byId.getValue(e1).hourlyRateCents)
        assertEquals(BillingStatus.Invoiced, byId.getValue(e1).billingStatus)

        entries.bulkEdit(listOf(e1, e2), BulkEdit(clientId = Change.Set(b)))
        assertEquals(setOf(b), all().map { it.work.clientId }.toSet())

        entries.deleteEntries(listOf(e1, e2))
        assertEquals(0, all().size)
    }

    @Test
    fun invoiceLinksEntriesAndPaysThem() = runTest {
        val rate = catalog.addRate(account, "Std", 2000)
        val e1 = entries.addEntry(account, now - 10.hours, now - 9.hours, "", WorkSelection(rateId = rate))
        val inv = invoices.create(account, null, invoices.suggestNumber(account), LocalDate(2026, 12, 14), null, null, listOf(e1), 1.hours, 2000, true, true)
        assertEquals("INV-0001", invoices.observe(account).first().single().number)
        assertEquals("INV-0002", invoices.suggestNumber(account))
        assertEquals(BillingStatus.Invoiced, all().single().billingStatus)
        assertEquals(inv, all().single().invoiceId)

        invoices.payInFull(inv, LocalDate(2026, 12, 15))
        assertEquals(BillingStatus.Paid, all().single().billingStatus)
        assertEquals(2000, all().single().lockedAmountCents)
        assertEquals(1, invoices.observeEntries(inv).first().size)

        assertEquals(BillingStatus.Paid, all().single().billingStatus)

        invoices.delete(inv)
        assertEquals(0, invoices.observe(account).first().size)
        assertEquals(BillingStatus.Unbilled, all().single().billingStatus) // back to not invoiced, paid or not
        assertEquals(null, all().single().invoiceId)
        assertEquals(null, all().single().lockedAmountCents)
    }

    @Test
    fun invoiceGroupsHaveSubtotals() = runTest {
        fun row(id: String, day: Int, client: String, minutes: Int, cents: Long?) = com.timewatch.shared.report.ReportRow(
            id, LocalDate(2026, 12, day), kotlinx.datetime.LocalDateTime(2026, 12, day, 8, 0), null, client, "", "",
            kotlin.time.Duration.ZERO, minutes.minutes, kotlin.time.Duration.ZERO, null, cents, "", BillingStatus.Unbilled,
        )
        val report = com.timewatch.shared.report.TimeReport(
            LocalDate(2026, 12, 1), LocalDate(2026, 12, 31), null,
            listOf(row("a", 7, "Bob", 60, 1000), row("b", 8, "", 30, null), row("c", 14, "acme", 90, 2500), row("d", 15, "Bob", 60, 1000)),
            emptyList(), 240.minutes, kotlin.time.Duration.ZERO, 4500,
        )
        val byClient = report.groups(com.timewatch.shared.report.ReportGrouping.Client)
        assertEquals(listOf("acme", "Bob", ""), byClient.map { it.name }) // alphabetical, none last
        assertEquals(120.minutes, byClient[1].worked)
        assertEquals(2000L, byClient[1].amountCents)
        assertEquals(null, byClient[2].amountCents)
        // Weeks starting Monday: Dec 7 and Dec 14, 2026 are Mondays.
        val byWeek = report.groups(com.timewatch.shared.report.ReportGrouping.Week, kotlinx.datetime.DayOfWeek.MONDAY)
        assertEquals(listOf(LocalDate(2026, 12, 7), LocalDate(2026, 12, 14)), byWeek.map { it.date })
        assertEquals(listOf(2, 2), byWeek.map { it.rows.size })
        assertEquals(1, report.groups(com.timewatch.shared.report.ReportGrouping.Month).size)

        val e1 = entries.addEntry(account, now - 10.hours, now - 9.hours, "", WorkSelection())
        val inv = invoices.create(account, null, "G-1", LocalDate(2026, 12, 14), null, null, listOf(e1), 1.hours, null, true, true,
            groupBy = com.timewatch.shared.report.ReportGrouping.Week)
        assertEquals(com.timewatch.shared.report.ReportGrouping.Week, invoices.get(inv)!!.groupBy)
        // The note can be set before paying and survives paying and un-paying.
        invoices.setNote(inv, " call first ")
        assertEquals("call first", invoices.get(inv)!!.note)
        invoices.addPayment(inv, 0, LocalDate(2026, 12, 15), "123", "check")
        assertEquals(true, invoices.get(inv)!!.paid)
        invoices.clearPayments(inv)
        assertEquals("call first", invoices.get(inv)!!.note)
    }

    @Test
    fun invoiceNumbersCountUp() {
        assertEquals("INV-0001", nextInvoiceNumber(emptyList()))
        assertEquals("2026-10", nextInvoiceNumber(listOf("2026-9", "2026-07")))
        assertEquals("A100", nextInvoiceNumber(listOf("A099", "x")))
    }

    @Test
    fun timetrackerImportIsRepeatable() = runTest {
        val backup = TimetrackerBackup(
            clients = listOf(TimetrackerBackup.Client(1, "Linn"), TimetrackerBackup.Client(2, "Dave")),
            projects = listOf(TimetrackerBackup.Project(1, 1, "Linn Hourly", 25.0), TimetrackerBackup.Project(2, 2, "Dave hourly", 0.0)),
            times = listOf(
                TimetrackerBackup.Time(1, 1, "Linn", 1, "Linn Hourly", "planting", LocalDateTime(2026, 11, 21, 14, 40), LocalDateTime(2026, 11, 21, 17, 29), 0, 25.0, 70.42, 0),
                TimetrackerBackup.Time(2, 2, "Dave", 2, "Dave hourly", "", LocalDateTime(2026, 7, 14, 17, 48), LocalDateTime(2026, 7, 15, 1, 43), 20, 0.0, 0.0, 3),
            ),
            invoices = listOf(TimetrackerBackup.Invoice(6, "INV-0001", 2, "Dave", LocalDate(2026, 8, 3), 455, 1303.21, 1303.21, listOf(2))),
        )
        val importer = TimetrackerImporter(db, clock)
        val first = importer.import(account, backup, TimeZone.UTC)
        assertEquals(2, first.entriesAdded)
        assertEquals(1, first.invoicesAdded)
        assertEquals(2, first.clientsAdded)
        val second = importer.import(account, backup, TimeZone.UTC)
        assertEquals(0, second.entriesAdded)
        assertEquals(2, second.entriesSkipped)
        assertEquals(0, second.invoicesAdded)

        val list = all().associateBy { it.note }
        val linn = list.getValue("planting")
        assertEquals(2500, linn.hourlyRateCents)
        assertEquals(BillingStatus.Unbilled, linn.billingStatus)
        assertEquals(169.minutes, linn.worked(now))
        val dave = list.getValue("")
        assertEquals(BillingStatus.Paid, dave.billingStatus)
        assertEquals(455.minutes, dave.worked(now))
        val invoice = invoices.observe(account).first().single()
        assertEquals(130321, invoice.totalCents)
        assertEquals(true, invoice.paid)
        assertEquals(invoice.id, dave.invoiceId)
        assertEquals(2, catalog.observe(account).first().activeProjects.size)
    }
}
