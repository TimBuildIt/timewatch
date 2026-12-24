package com.timewatch.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Invoice
import com.timewatch.shared.model.InvoiceExtras
import com.timewatch.shared.model.InvoiceItem
import com.timewatch.shared.model.InvoicePayment
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.nextInvoiceNumber
import com.timewatch.shared.report.ReportGrouping
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

/**
 * Invoice history. Making an invoice links its entries to it and marks them invoiced. Payments are
 * recorded one by one; once they add up to the total the invoice and its entries are paid (which
 * locks the entries' amounts), and if they drop below it again everything goes back to invoiced.
 */
class InvoiceRepository(
    private val db: TimewatchDatabase,
    private val entries: TimeEntryRepository,
    private val clock: Clock = Clock.System,
    private val ioContext: CoroutineContext = Dispatchers.Default,
    private val newId: () -> String = { Uuid.random().toString() },
) {
    fun observe(accountId: String): Flow<List<Invoice>> =
        combine(
            db.invoiceQueries.selectAll(accountId).asFlow().mapToList(ioContext),
            db.invoicePaymentQueries.selectForAccount(accountId).asFlow().mapToList(ioContext),
        ) { rows, payments ->
            val byInvoice = payments.groupBy { it.invoice_id }
            rows.map { row ->
                val list = byInvoice[row.id].orEmpty()
                row.toModel(list.sumOf { it.amount_cents }).copy(paymentText = list.joinToString(" ") { "${it.check_number} ${it.note}" })
            }
        }

    /** Entries on [invoiceId], oldest first, with their breaks. Updates live. */
    fun observeEntries(invoiceId: String): Flow<List<TimeEntry>> =
        combine(
            db.timeEntryQueries.selectForInvoice(invoiceId).asFlow().mapToList(ioContext),
            db.timePauseQueries.selectForInvoice(invoiceId).asFlow().mapToList(ioContext),
        ) { rows, pauseRows ->
            val byEntry = pauseRows.map { it.toModel() }.groupBy { it.entryId }
            rows.map { it.toModel(byEntry[it.id].orEmpty()) }
        }

    /** Payments toward [invoiceId], oldest first. Updates live. */
    fun observePayments(invoiceId: String): Flow<List<InvoicePayment>> =
        db.invoicePaymentQueries.selectForInvoice(invoiceId).asFlow().mapToList(ioContext).map { rows -> rows.map { it.toModel() } }

    suspend fun get(id: String): Invoice? = withContext(ioContext) {
        db.invoiceQueries.selectById(id).executeAsOneOrNull()?.toModel(paidCents(id))
    }

    /** The ids of the entries on [invoiceId]. */
    suspend fun entryIds(invoiceId: String): List<String> = withContext(ioContext) {
        db.timeEntryQueries.selectForInvoice(invoiceId).executeAsList().map { it.id }
    }

    /** The extra line items of [invoiceId], in order, with the tax and adjustment it was made with. */
    suspend fun extras(invoice: Invoice, taxName: String): InvoiceExtras = withContext(ioContext) {
        InvoiceExtras(
            items = db.invoiceItemQueries.selectForInvoice(invoice.id).executeAsList().map {
                InvoiceItem(it.description, it.quantity_thousandths, it.unit_cents, it.markup_thousandths, it.taxable != 0L)
            },
            taxRateId = invoice.taxRateId,
            taxName = taxName,
            taxPercentThousandths = invoice.taxPercentThousandths,
            taxOnTime = invoice.taxOnTime,
            timeCents = (invoice.totalCents ?: 0) - invoice.itemsCents - invoice.taxCents - invoice.adjustCents,
            adjustCents = invoice.adjustCents,
        )
    }

    suspend fun suggestNumber(accountId: String): String = withContext(ioContext) {
        nextInvoiceNumber(db.invoiceQueries.selectNumbers(accountId).executeAsList())
    }

    /**
     * Saves an invoice for [entryIds] and marks those entries invoiced (paid entries stay paid).
     * Entries already on another invoice move to this one. [timeCents] is what the time comes to.
     */
    suspend fun create(
        accountId: String,
        clientId: String?,
        number: String,
        issuedOn: LocalDate,
        periodFrom: LocalDate?,
        periodTo: LocalDate?,
        entryIds: Collection<String>,
        worked: Duration,
        timeCents: Long?,
        showAmounts: Boolean,
        showNotes: Boolean,
        extras: InvoiceExtras = InvoiceExtras(),
        groupBy: ReportGrouping = ReportGrouping.None,
        note: String = "",
    ): String = withContext(ioContext) {
        val clean = checked(number, entryIds, extras)
        val now = clock.now()
        db.transactionWithResult {
            requireUniqueNumber(accountId, clean, exceptId = null)
            val id = newId()
            db.invoiceQueries.insert(
                id, accountId, clientId, clean, issuedOn.toString(), null, null, 0, null,
                "invoiced", showAmounts.toLong(), showNotes.toLong(), "", null, now.ms, now.ms,
            )
            write(id, clientId, clean, issuedOn, periodFrom, periodTo, worked, timeCents, showAmounts, showNotes, extras, groupBy, note, now)
            insertItems(id, accountId, extras, now)
            linkEntries(id, entryIds, invoicePaid = false, now)
            id
        }
    }

    /**
     * Changes an invoice: its details, line items, tax, adjustment and which entries are on it.
     * Entries taken off go back to not invoiced; entries added are marked invoiced, or paid when the
     * invoice is paid. A new total can make it paid or unpaid.
     */
    suspend fun update(
        invoiceId: String,
        clientId: String?,
        number: String,
        issuedOn: LocalDate,
        periodFrom: LocalDate?,
        periodTo: LocalDate?,
        entryIds: Collection<String>,
        worked: Duration,
        timeCents: Long?,
        showAmounts: Boolean,
        showNotes: Boolean,
        extras: InvoiceExtras,
        groupBy: ReportGrouping,
        note: String,
    ) = withContext(ioContext) {
        val clean = checked(number, entryIds, extras)
        val now = clock.now()
        db.transaction {
            val row = db.invoiceQueries.selectById(invoiceId).executeAsOneOrNull()?.takeIf { it.deleted_at == null }
                ?: throw TimeTrackingException("That invoice no longer exists.")
            requireUniqueNumber(row.account_id, clean, exceptId = invoiceId)
            write(invoiceId, clientId, clean, issuedOn, periodFrom, periodTo, worked, timeCents, showAmounts, showNotes, extras, groupBy, note, now)
            db.invoiceItemQueries.softDeleteForInvoice(now.ms, invoiceId)
            insertItems(invoiceId, row.account_id, extras, now)
            val keep = entryIds.toSet()
            val removed = db.timeEntryQueries.selectForInvoice(invoiceId).executeAsList().map { it.id }.filter { it !in keep }
            removed.chunked(500).forEach { db.timeEntryQueries.updateInvoice(null, now.ms, it) }
            entries.applyStatus(removed, BillingStatus.Unbilled, now)
            linkEntries(invoiceId, entryIds, invoicePaid = row.status == "paid", now)
            refreshPaid(invoiceId, now)
        }
    }

    /** Records a payment of [amountCents]. The invoice is paid once its payments reach its total. */
    suspend fun addPayment(invoiceId: String, amountCents: Long, paidOn: LocalDate, checkNumber: String = "", note: String = "") = withContext(ioContext) {
        if (amountCents < 0) throw TimeTrackingException("A payment can't be negative.")
        val now = clock.now()
        db.transaction {
            val row = db.invoiceQueries.selectById(invoiceId).executeAsOneOrNull()?.takeIf { it.deleted_at == null }
                ?: throw TimeTrackingException("That invoice no longer exists.")
            db.invoicePaymentQueries.insert(newId(), row.account_id, invoiceId, paidOn.toString(), amountCents, checkNumber.trim(), note.trim(), now.ms, now.ms)
            refreshPaid(invoiceId, now)
        }
    }

    suspend fun updatePayment(paymentId: String, amountCents: Long, paidOn: LocalDate, checkNumber: String, note: String) = withContext(ioContext) {
        if (amountCents < 0) throw TimeTrackingException("A payment can't be negative.")
        val now = clock.now()
        db.transaction {
            val row = db.invoicePaymentQueries.selectById(paymentId).executeAsOneOrNull()
                ?: throw TimeTrackingException("That payment no longer exists.")
            db.invoicePaymentQueries.update(paidOn.toString(), amountCents, checkNumber.trim(), note.trim(), now.ms, paymentId)
            refreshPaid(row.invoice_id, now)
        }
    }

    suspend fun deletePayment(paymentId: String) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            val row = db.invoicePaymentQueries.selectById(paymentId).executeAsOneOrNull() ?: return@transaction
            db.invoicePaymentQueries.softDelete(now.ms, paymentId)
            refreshPaid(row.invoice_id, now)
        }
    }

    /** Pays what is still owed on [invoiceId] in one payment dated [paidOn]. Nothing happens if it is already paid. */
    suspend fun payInFull(invoiceId: String, paidOn: LocalDate) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            val row = db.invoiceQueries.selectById(invoiceId).executeAsOneOrNull()?.takeIf { it.deleted_at == null } ?: return@transaction
            if (row.status == "paid") return@transaction
            val due = (row.total_cents ?: 0) - paidCents(invoiceId)
            db.invoicePaymentQueries.insert(newId(), row.account_id, invoiceId, paidOn.toString(), maxOf(due, 0), "", "", now.ms, now.ms)
            refreshPaid(invoiceId, now)
        }
    }

    /** Removes every payment on [invoiceId], so it is no longer paid. */
    suspend fun clearPayments(invoiceId: String) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            db.invoicePaymentQueries.softDeleteForInvoice(now.ms, invoiceId)
            refreshPaid(invoiceId, now)
        }
    }

    /** The invoice's own note (not a payment's), editable whether it is paid or not. */
    suspend fun setNote(invoiceId: String, note: String) = withContext(ioContext) {
        db.invoiceQueries.setNote(note.trim(), clock.now().ms, invoiceId)
    }

    /** Removes the invoice from the history. All its entries go back to not invoiced, paid ones too (their amounts unlock). */
    suspend fun delete(invoiceId: String) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            val rows = db.timeEntryQueries.selectForInvoice(invoiceId).executeAsList()
            db.timeEntryQueries.clearInvoice(now.ms, invoiceId)
            entries.applyStatus(rows.map { it.id }, BillingStatus.Unbilled, now)
            db.invoiceItemQueries.softDeleteForInvoice(now.ms, invoiceId)
            db.invoicePaymentQueries.softDeleteForInvoice(now.ms, invoiceId)
            db.invoiceQueries.softDelete(now.ms, invoiceId)
        }
    }

    // ---- Inside transactions

    private fun checked(number: String, entryIds: Collection<String>, extras: InvoiceExtras): String {
        extras.items.forEach { item ->
            if (item.description.isBlank()) throw TimeTrackingException("Every line item needs a description.")
            if (item.quantityThousandths <= 0) throw TimeTrackingException("\"${item.description}\" needs a quantity above 0.")
        }
        val clean = number.trim().ifEmpty { throw TimeTrackingException("Enter an invoice number.") }
        if (entryIds.isEmpty() && extras.items.isEmpty()) throw TimeTrackingException("There is nothing to invoice.")
        return clean
    }

    private fun requireUniqueNumber(accountId: String, number: String, exceptId: String?) {
        if (db.invoiceQueries.selectAll(accountId).executeAsList().any { it.id != exceptId && it.number.equals(number, ignoreCase = true) }) {
            throw TimeTrackingException("Invoice $number already exists.")
        }
    }

    /** Everything on the invoice row besides its status. The total is time + items + tax + adjustment. */
    private fun write(
        id: String, clientId: String?, number: String, issuedOn: LocalDate, periodFrom: LocalDate?, periodTo: LocalDate?,
        worked: Duration, timeCents: Long?, showAmounts: Boolean, showNotes: Boolean, extras: InvoiceExtras, groupBy: ReportGrouping,
        note: String, now: Instant,
    ) {
        // Tax on time is worked out from this invoice's own time.
        val extras = extras.copy(timeCents = timeCents ?: 0)
        val total = if (timeCents == null && extras.isEmpty) null else extras.totalCents
        db.invoiceQueries.updateInvoice(
            clientId, number, issuedOn.toString(), periodFrom?.toString(), periodTo?.toString(), worked.inWholeMinutes, total,
            showAmounts.toLong(), showNotes.toLong(), note.trim(), extras.itemsCents, extras.taxRateId, extras.taxPercentThousandths,
            extras.taxCents, extras.taxOnTime.toLong(), groupBy.name, extras.adjustCents, now.ms, id,
        )
    }

    private fun insertItems(invoiceId: String, accountId: String, extras: InvoiceExtras, now: Instant) {
        extras.items.forEachIndexed { i, item ->
            db.invoiceItemQueries.insert(
                newId(), accountId, invoiceId, i.toLong(), item.description.trim(), item.quantityThousandths, item.unitCents,
                item.markupThousandths, item.taxable.toLong(), item.amountCents, now.ms, now.ms,
            )
        }
    }

    /** Puts [entryIds] on the invoice. They become invoiced, or paid if the invoice is; entries already paid stay paid. */
    private fun linkEntries(invoiceId: String, entryIds: Collection<String>, invoicePaid: Boolean, now: Instant) {
        val rows = entryIds.chunked(500).flatMap { db.timeEntryQueries.selectByIds(it).executeAsList() }
        val added = rows.filter { it.invoice_id != invoiceId }
        entryIds.chunked(500).forEach { db.timeEntryQueries.updateInvoice(invoiceId, now.ms, it) }
        if (invoicePaid) entries.applyStatus(added.map { it.id }, BillingStatus.Paid, now)
        else entries.applyStatus(added.filter { it.billing_status != BillingStatus.Paid.dbValue }.map { it.id }, BillingStatus.Invoiced, now)
    }

    private fun paidCents(invoiceId: String): Long =
        db.invoicePaymentQueries.selectForInvoice(invoiceId).executeAsList().sumOf { it.amount_cents }

    /**
     * Paid once there is a payment and the payments reach the total. When that changes, the
     * invoice's entries follow: all paid, or all back to invoiced.
     */
    private fun refreshPaid(invoiceId: String, now: Instant) {
        val row = db.invoiceQueries.selectById(invoiceId).executeAsOneOrNull() ?: return
        val payments = db.invoicePaymentQueries.selectForInvoice(invoiceId).executeAsList()
        val paid = payments.isNotEmpty() && payments.sumOf { it.amount_cents } >= (row.total_cents ?: 0)
        val status = if (paid) "paid" else "invoiced"
        // Touch the row either way, so lists showing the paid amount update.
        db.invoiceQueries.setStatus(status, now.ms, invoiceId)
        if (status != row.status) {
            val ids = db.timeEntryQueries.selectForInvoice(invoiceId).executeAsList().map { it.id }
            entries.applyStatus(ids, if (paid) BillingStatus.Paid else BillingStatus.Invoiced, now)
        }
    }
}

private fun Boolean.toLong(): Long = if (this) 1L else 0L

internal fun com.timewatch.shared.db.Invoice.toModel(paidCents: Long = 0) = Invoice(
    id = id,
    accountId = account_id,
    clientId = client_id,
    number = number,
    issuedOn = LocalDate.parse(issued_on),
    periodFrom = period_from?.let(LocalDate::parse),
    periodTo = period_to?.let(LocalDate::parse),
    worked = worked_minutes.minutes,
    totalCents = total_cents,
    paid = status == "paid",
    showAmounts = show_amounts != 0L,
    showNotes = show_notes != 0L,
    note = note,
    checkNumber = check_number,
    paidNote = paid_note,
    paidOn = paid_on?.let(LocalDate::parse),
    itemsCents = items_cents,
    taxRateId = tax_rate_id,
    taxPercentThousandths = tax_percent_thousandths,
    taxCents = tax_cents,
    taxOnTime = tax_on_time != 0L,
    groupBy = ReportGrouping.of(group_by),
    adjustCents = adjust_cents,
    paidCents = paidCents,
)

internal fun com.timewatch.shared.db.Invoice_payment.toModel() = InvoicePayment(
    id = id,
    invoiceId = invoice_id,
    paidOn = LocalDate.parse(paid_on),
    amountCents = amount_cents,
    checkNumber = check_number,
    note = note,
)
