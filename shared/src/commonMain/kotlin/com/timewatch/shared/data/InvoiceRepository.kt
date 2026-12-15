package com.timewatch.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Invoice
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
    ): String = withContext(ioContext) {
        val clean = number.trim().ifEmpty { throw TimeTrackingException("Enter an invoice number.") }
        if (entryIds.isEmpty()) throw TimeTrackingException("There are no entries to invoice.")
        val now = clock.now()
        db.transactionWithResult {
            if (db.invoiceQueries.selectAll(accountId).executeAsList().any { it.number.equals(clean, ignoreCase = true) }) {
                throw TimeTrackingException("Invoice $clean already exists.")
            }
            val id = newId()
            db.invoiceQueries.insert(
                id, accountId, clientId, clean, issuedOn.toString(), periodFrom?.toString(), periodTo?.toString(),
                worked.inWholeMinutes, totalCents, "invoiced", showAmounts.toLong(), showNotes.toLong(), "", null, now.ms, now.ms,
            )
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
            db.invoiceQueries.updatePaid(
                if (paid) "paid" else "invoiced",
                if (paid) checkNumber.trim() else "",
                if (paid) note.trim() else "",
                if (paid) paidOn?.toString() else null,
                now.ms, invoiceId,
            )
            val ids = db.timeEntryQueries.selectForInvoice(invoiceId).executeAsList().map { it.id }
            entries.applyStatus(ids, if (paid) BillingStatus.Paid else BillingStatus.Invoiced, now)
        }
    }

    /** Removes the invoice from the history. Its entries go back to not invoiced, unless they were paid. */
    suspend fun delete(invoiceId: String) = withContext(ioContext) {
        val now = clock.now()
        db.transaction {
            val rows = db.timeEntryQueries.selectForInvoice(invoiceId).executeAsList()
            db.timeEntryQueries.clearInvoice(now.ms, invoiceId)
            entries.applyStatus(rows.filter { it.billing_status != BillingStatus.Paid.dbValue }.map { it.id }, BillingStatus.Unbilled, now)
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
)
