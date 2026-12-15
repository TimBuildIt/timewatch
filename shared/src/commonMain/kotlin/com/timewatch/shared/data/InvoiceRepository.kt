package com.timewatch.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Invoice
import com.timewatch.shared.model.InvoiceExtras
import com.timewatch.shared.model.InvoiceItem
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.nextInvoiceNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDate
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

/**
 * Invoice history. Making an invoice links its entries to it and marks them invoiced; marking the
 * invoice paid marks its entries paid (which locks their amounts).
 */
class InvoiceRepository(
    private val db: TimewatchDatabase,
    private val entries: TimeEntryRepository,
    private val clock: Clock = Clock.System,
    private val ioContext: CoroutineContext = Dispatchers.Default,
    private val newId: () -> String = { Uuid.random().toString() },
) {
    fun observe(accountId: String): Flow<List<Invoice>> =
        db.invoiceQueries.selectAll(accountId).asFlow().mapToList(ioContext).map { rows -> rows.map { it.toModel() } }

    /** Entries on [invoiceId], oldest first, with their breaks. Updates live. */
    fun observeEntries(invoiceId: String): Flow<List<TimeEntry>> =
        combine(
            db.timeEntryQueries.selectForInvoice(invoiceId).asFlow().mapToList(ioContext),
            db.timePauseQueries.selectForInvoice(invoiceId).asFlow().mapToList(ioContext),
        ) { rows, pauseRows ->
            val byEntry = pauseRows.map { it.toModel() }.groupBy { it.entryId }
            rows.map { it.toModel(byEntry[it.id].orEmpty()) }
        }

    suspend fun get(id: String): Invoice? = withContext(ioContext) {
        db.invoiceQueries.selectById(id).executeAsOneOrNull()?.toModel()
    }

    /** The extra line items of [invoiceId], in order, with the tax it was made with. */
    suspend fun extras(invoice: Invoice, taxName: String): InvoiceExtras = withContext(ioContext) {
        InvoiceExtras(
            items = db.invoiceItemQueries.selectForInvoice(invoice.id).executeAsList().map {
                InvoiceItem(it.description, it.quantity_thousandths, it.unit_cents, it.markup_thousandths, it.taxable != 0L)
            },
            taxRateId = invoice.taxRateId,
            taxName = taxName,
            taxPercentThousandths = invoice.taxPercentThousandths,
            taxOnTime = invoice.taxOnTime,
            timeCents = (invoice.totalCents ?: 0) - invoice.itemsCents - invoice.taxCents,
        )
    }

    suspend fun suggestNumber(accountId: String): String = withContext(ioContext) {
        nextInvoiceNumber(db.invoiceQueries.selectNumbers(accountId).executeAsList())
    }

    /**
     * Saves an invoice for [entryIds] and marks those entries invoiced (paid entries stay paid).
     * Entries already on another invoice move to this one.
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
        totalCents: Long?,
        showAmounts: Boolean,
        showNotes: Boolean,
        extras: InvoiceExtras = InvoiceExtras(),
        groupBy: com.timewatch.shared.report.ReportGrouping = com.timewatch.shared.report.ReportGrouping.None,
    ): String = withContext(ioContext) {
        // Tax on time is worked out from this invoice's own time.
        val extras = extras.copy(timeCents = totalCents ?: 0)
        extras.items.forEach { item ->
            if (item.description.isBlank()) throw TimeTrackingException("Every line item needs a description.")
            if (item.quantityThousandths <= 0) throw TimeTrackingException("\"${item.description}\" needs a quantity above 0.")
        }
        val clean = number.trim().ifEmpty { throw TimeTrackingException("Enter an invoice number.") }
        if (entryIds.isEmpty() && extras.items.isEmpty()) throw TimeTrackingException("There is nothing to invoice.")
        val now = clock.now()
        db.transactionWithResult {
            if (db.invoiceQueries.selectAll(accountId).executeAsList().any { it.number.equals(clean, ignoreCase = true) }) {
                throw TimeTrackingException("Invoice $clean already exists.")
            }
            val id = newId()
            db.invoiceQueries.insert(
                id, accountId, clientId, clean, issuedOn.toString(), periodFrom?.toString(), periodTo?.toString(),
                worked.inWholeMinutes,
                if (totalCents == null && extras.isEmpty) null else (totalCents ?: 0) + extras.itemsCents + extras.taxCents,
                "invoiced", showAmounts.toLong(), showNotes.toLong(), "", null, now.ms, now.ms,
            )
            extras.items.forEachIndexed { i, item ->
                db.invoiceItemQueries.insert(
                    newId(), accountId, id, i.toLong(), item.description.trim(), item.quantityThousandths, item.unitCents,
                    item.markupThousandths, item.taxable.toLong(), item.amountCents, now.ms, now.ms,
                )
            }
            if (!extras.isEmpty || extras.taxPercentThousandths != null) {
                db.invoiceQueries.setExtras(extras.itemsCents, extras.taxRateId, extras.taxPercentThousandths, extras.taxCents, extras.taxOnTime.toLong(), now.ms, id)
            }
            if (groupBy != com.timewatch.shared.report.ReportGrouping.None) db.invoiceQueries.setGroupBy(groupBy.name, now.ms, id)
            entryIds.chunked(500).forEach { db.timeEntryQueries.updateInvoice(id, now.ms, it) }
            val notPaid = entryIds.chunked(500).flatMap { db.timeEntryQueries.selectByIds(it).executeAsList() }
                .filter { it.billing_status != BillingStatus.Paid.dbValue }.map { it.id }
            entries.applyStatus(notPaid, BillingStatus.Invoiced, now)
            id
        }
    }

    /**
     * Paid marks every entry on the invoice paid and records [checkNumber], [note] and [paidOn];
     * unpaid puts the entries back to invoiced and clears those.
     */
    suspend fun setPaid(invoiceId: String, paid: Boolean, checkNumber: String = "", note: String = "", paidOn: LocalDate? = null) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            // The note belongs to the invoice, paid or not: un-paying keeps it.
            val keptNote = db.invoiceQueries.selectById(invoiceId).executeAsOneOrNull()?.paid_note.orEmpty()
            db.invoiceQueries.updatePaid(
                if (paid) "paid" else "invoiced",
                if (paid) checkNumber.trim() else "",
                if (paid) note.trim() else keptNote,
                if (paid) paidOn?.toString() else null,
                now.ms, invoiceId,
            )
            val ids = db.timeEntryQueries.selectForInvoice(invoiceId).executeAsList().map { it.id }
            entries.applyStatus(ids, if (paid) BillingStatus.Paid else BillingStatus.Invoiced, now)
        }
    }

    /** Changes how a paid invoice was paid, without touching its entries. */
    suspend fun updatePayment(invoiceId: String, checkNumber: String, note: String, paidOn: LocalDate?) = withContext(ioContext) {
        db.invoiceQueries.updatePaid("paid", checkNumber.trim(), note.trim(), paidOn?.toString(), clock.now().ms, invoiceId)
    }

    /** The invoice's note, editable whether it is paid or not. */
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
            db.invoiceQueries.softDelete(now.ms, invoiceId)
        }
    }
}

private fun Boolean.toLong(): Long = if (this) 1L else 0L

internal fun com.timewatch.shared.db.Invoice.toModel() = Invoice(
    id = id,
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
    groupBy = com.timewatch.shared.report.ReportGrouping.of(group_by),
)
