package com.timewatch.app.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.TimewatchApp
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.EntryItem
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.EditTarget
import com.timewatch.app.ui.components.EntryEditor
import com.timewatch.app.ui.components.EntryRow
import com.timewatch.app.ui.components.ExpandArrow
import com.timewatch.app.ui.components.DateBox
import androidx.compose.material3.OutlinedTextField
import kotlinx.datetime.toLocalDateTime
import com.timewatch.app.ui.components.color
import com.timewatch.app.ui.rememberNow
import com.timewatch.app.ui.runAction
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.Invoice
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.report.ExportOptions
import com.timewatch.shared.report.ReportBuilder
import com.timewatch.shared.report.TimeReport
import com.timewatch.shared.time.formatHoursMinutes
import kotlinx.coroutines.launch

/** Invoices tab: the invoice history, newest first. + makes a new invoice. */
@Composable
fun InvoicesScreen() {
    var building by rememberSaveable { mutableStateOf(false) }
    if (building) {
        InvoiceBuilder(onBack = { building = false })
        return
    }

    val context = LocalContext.current
    val container = (context.applicationContext as TimewatchApp).container
    val vm = appViewModel { EntriesViewModel(it) }
    val catalogVm = appViewModel { CatalogViewModel(it) }
    val catalog by catalogVm.catalog.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val invoices by remember { container.scopedInvoices() }.collectAsStateWithLifecycle(null)
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Invoices", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    com.timewatch.app.ui.components.CompanyFilterChip()
                }
            }
            val list = invoices
            if (list != null && list.isEmpty()) {
                item {
                    Text(
                        "No invoices yet. Tap + to make one from your recorded time.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(list.orEmpty(), key = { it.id }) { invoice ->
                InvoiceRow(invoice, catalog, settings.currency, expanded = open == invoice.id) {
                    open = if (open == invoice.id) null else invoice.id
                }
                if (open == invoice.id) InvoiceDetails(invoice, catalog, settings.currency, vm, catalogVm)
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
        FloatingActionButton(
            onClick = { building = true },
            shape = MaterialTheme.shapes.small,
            containerColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Filled.Add, contentDescription = "New invoice") }
    }
}

/**
 * ```
 * ▌ INV-0007   Acme                 $1,234.00  >
 * ▌ Dec 14, 2026 · 32h 15m
 * ```
 * Yellow bar while unpaid, green once paid.
 */
@Composable
private fun InvoiceRow(invoice: Invoice, catalog: Catalog, currency: String, expanded: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onClick)) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(invoice.status.color()))
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 10.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(invoice.number, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    catalog.client(invoice.clientId)?.name ?: "",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 16.dp),
                )
                Text(invoice.totalCents?.let { formatMoney(it, currency) } ?: "", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "${Fmt.date(invoice.issuedOn)} · ${invoice.worked.formatHoursMinutes()} · ${if (invoice.paid) "Paid" else "Not paid"}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ExpandArrow(expanded, Modifier.align(Alignment.CenterVertically).padding(horizontal = 12.dp))
    }
}

/** Under an opened invoice: its entries, and paid / PDF / delete actions. */
@Composable
private fun InvoiceDetails(invoice: Invoice, catalog: Catalog, currency: String, vm: EntriesViewModel, catalogVm: CatalogViewModel) {
    val context = LocalContext.current
    val container = (context.applicationContext as TimewatchApp).container
    val scope = rememberCoroutineScope()
    val entries by remember(invoice.id) { container.invoices.observeEntries(invoice.id) }.collectAsStateWithLifecycle(emptyList())
    val now by rememberNow()
    val periods = vm.periods
    val sheet = remember(entries, now, catalog) { vm.timesheet(entries, now, catalog) }
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var askPaid by remember { mutableStateOf(false) }
    var editPayment by remember { mutableStateOf(false) }
    val report = remember(entries, invoice, catalog, sheet) { invoiceReport(invoice, entries, catalog, sheet) }
    var extras by remember { mutableStateOf(com.timewatch.shared.model.InvoiceExtras()) }
    LaunchedEffect(invoice) { extras = container.invoices.extras(invoice, catalog.taxRate(invoice.taxRateId)?.name.orEmpty()) }
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val options = settings.exportOptions(context, invoice.showAmounts, invoice.showNotes, extras, catalog.client(invoice.clientId)?.contact ?: com.timewatch.shared.model.ContactInfo(), invoice.issuedOn, invoice.groupBy)

    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val target = if (invoice.paid) BillingStatus.Invoiced else BillingStatus.Paid
            Button(
                onClick = {
                    if (invoice.paid) scope.launch { container.runAction { container.invoices.setPaid(invoice.id, false) } }
                    else askPaid = true
                },
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(containerColor = target.color(), contentColor = Color.Black),
                modifier = Modifier.weight(1f),
            ) { Text(if (invoice.paid) "Mark not paid" else "Mark paid") }
            OutlinedButton(
                onClick = { report?.let { ReportExporter.sharePdf(context, it, currency, options, container::showMessage) } },
                enabled = report != null,
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("PDF")
            }
            IconButton(onClick = { report?.let { ReportExporter.print(context, it, currency, options, container::showMessage) } }, enabled = report != null) {
                Icon(Icons.Filled.Print, contentDescription = "Print invoice")
            }
            IconButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete invoice", tint = MaterialTheme.colorScheme.error)
            }
        }
        if (invoice.paid) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(
                        invoice.paidOn?.let { "Paid ${Fmt.date(it)}" } ?: "Paid",
                        invoice.checkNumber.takeIf { it.isNotBlank() }?.let { "Check #$it" },
                        invoice.paidNote.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BillingStatus.Paid.color(),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { editPayment = true }) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit payment")
                }
            }
        }
        if (entries.isEmpty() && extras.items.isEmpty()) {
            Text("No entries are linked to this invoice.", modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        entries.forEach { entry ->
            EntryRow(
                EntryItem.of(entry, sheet), periods.timeZone, catalog, currency, showDate = true,
                onClick = { editing = EditTarget.Existing(entry) },
            )
        }
        extras.items.forEach { item ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    "${item.description} · ${com.timewatch.shared.model.formatThousandths(item.quantityThousandths)} × ${formatMoney(item.markedUpUnitCents, currency)}" +
                        if (item.taxable) " · taxable" else "",
                    modifier = Modifier.weight(1f),
                )
                Text(formatMoney(item.amountCents, currency), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            }
        }
        if (invoice.taxCents > 0) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(extras.taxLabel(), modifier = Modifier.weight(1f))
                Text(formatMoney(invoice.taxCents, currency), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            }
        }
        if (report != null) {
            TextButton(onClick = { showPreview = !showPreview }, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(if (showPreview) "Hide preview" else "Show PDF preview")
            }
            if (showPreview) Box(Modifier.padding(12.dp)) { PdfPreview(report, currency, options) }
        }
    }

    editing?.let { EntryEditor(it, vm, catalogVm, catalog, currency, periods.timeZone, onClose = { editing = null }) }
    if (askPaid) {
        MarkPaidDialog(invoice, onDismiss = { askPaid = false }) { check, note, date ->
            askPaid = false
            scope.launch { container.runAction { container.invoices.setPaid(invoice.id, true, check, note, date) } }
        }
    }
    if (editPayment) {
        MarkPaidDialog(invoice, editing = true, onDismiss = { editPayment = false }) { check, note, date ->
            editPayment = false
            scope.launch { container.runAction { container.invoices.updatePayment(invoice.id, check, note, date) } }
        }
    }
    if (confirmDelete) {
        com.timewatch.app.ui.components.ConfirmDeleteDialog(
            title = "Delete invoice ${invoice.number}?",
            text = "It is removed from the history. Its entries stay, and go back to not invoiced, even if they were paid.",
            onConfirm = {
                confirmDelete = false
                scope.launch { container.runAction { container.invoices.delete(invoice.id) } }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** The invoice as a report (for the PDF): its entries over its period. */
private fun invoiceReport(invoice: Invoice, entries: List<TimeEntry>, catalog: Catalog, sheet: com.timewatch.shared.pay.Timesheet): TimeReport? {
    if (entries.isEmpty()) {
        // Line items only.
        val day = invoice.periodFrom ?: invoice.issuedOn
        return ReportBuilder.build(sheet, day, invoice.periodTo ?: day, catalog, catalog.client(invoice.clientId)?.name).copy(invoiceNumber = invoice.number)
    }
    // Ends too, so work past midnight on the last day is included.
    val dates = entries.flatMap { listOfNotNull(sheet.periods.dateOf(it.start), it.end?.let(sheet.periods::dateOf)) }
    val from = minOf(invoice.periodFrom ?: dates.min(), dates.min())
    val to = maxOf(invoice.periodTo ?: dates.max(), dates.max())
    return ReportBuilder.build(sheet, from, to, catalog, catalog.client(invoice.clientId)?.name).copy(invoiceNumber = invoice.number)
}

/** Asks how an invoice was paid before marking it paid, or ([editing]) changes that afterwards. All fields are optional. */
@Composable
private fun MarkPaidDialog(invoice: Invoice, editing: Boolean = false, onDismiss: () -> Unit, onConfirm: (check: String, note: String, date: kotlinx.datetime.LocalDate) -> Unit) {
    val today = kotlinx.datetime.Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date
    var check by remember { mutableStateOf(if (editing) invoice.checkNumber else "") }
    var note by remember { mutableStateOf(if (editing) invoice.paidNote else "") }
    var date by remember { mutableStateOf(if (editing) invoice.paidOn ?: today else today) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing) "Payment for ${invoice.number}" else "Mark ${invoice.number} paid") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DateBox("Paid on", date, { date = it }, Modifier.fillMaxWidth())
                OutlinedTextField(check, { check = it }, label = { Text("Check number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
                if (!editing) Text(
                    "Every entry on this invoice is marked paid and keeps its amount.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(check, note, date) }) { Text(if (editing) "Save" else "Mark paid") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
