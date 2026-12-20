package com.timewatch.app.ui.reports

import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import com.timewatch.app.ui.components.sideClickable
import com.timewatch.app.ui.components.pullToReveal
import androidx.compose.foundation.layout.size
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.LocalDate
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
    val requestContainer = (LocalContext.current.applicationContext as TimewatchApp).container
    val request by requestContainer.invoiceRequests.collectAsStateWithLifecycle()
    // Entries picked on the calendar: a fresh builder preset with them.
    var preset by remember { mutableStateOf<com.timewatch.app.InvoiceRequest?>(null) }
    LaunchedEffect(request) {
        request?.let { preset = it; building = true; requestContainer.invoiceRequests.value = null }
    }
    if (building) {
        key(preset) { InvoiceBuilder(preset = preset, onBack = { building = false; preset = null }) }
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
    // Pull down for search and the filters (styled like the calendar page's).
    val tools = com.timewatch.app.ui.components.rememberListTools("invoices")
    var sort by rememberSaveable { mutableStateOf(InvoiceSort.Date) }
    var descending by rememberSaveable { mutableStateOf(true) }
    var fromDay by rememberSaveable { mutableStateOf<String?>(null) }
    var toDay by rememberSaveable { mutableStateOf<String?>(null) }
    var pickRange by remember { mutableStateOf(false) }
    var clientFilter by rememberSaveable { mutableStateOf(listOf<String>()) }
    var statusFilter by rememberSaveable { mutableStateOf(listOf<String>()) }
    var projectFilter by rememberSaveable { mutableStateOf(listOf<String>()) }
    var taskFilter by rememberSaveable { mutableStateOf(listOf<String>()) }
    var typeFilter by rememberSaveable { mutableStateOf(listOf<String>()) }
    val from = fromDay?.let(LocalDate::parse)
    val to = toDay?.let(LocalDate::parse)
    // Filter choices only list what the invoices in view hold: those in the date range, narrowed by the
    // filters to their left. Anything already picked stays so it can be unpicked.
    val inRange = invoices.orEmpty().filter { from == null || to == null || it.issuedOn in from..to }
    val projectScope = inRange.filter { clientFilter.isEmpty() || it.clientId in clientFilter }.map { it.id }.toSet()
    // Which projects and tasks each invoice holds, from its entries.
    val allEntries by remember { vm.observe(com.timewatch.shared.time.TimeRange(kotlinx.datetime.Instant.parse("1970-01-01T00:00:00Z"), kotlinx.datetime.Instant.parse("2200-01-01T00:00:00Z"))) }
        .collectAsStateWithLifecycle(emptyList())
    val catalogs by container.catalogs.collectAsStateWithLifecycle()
    val invoiced = remember(allEntries) { allEntries.filter { it.invoiceId != null }.groupBy { it.invoiceId!! } }
    val projectsOf = remember(invoiced) { invoiced.mapValues { (_, l) -> l.mapNotNull { it.work.projectId }.toSet() } }
    val tasksOf = remember(invoiced) { invoiced.mapValues { (_, l) -> l.mapNotNull { it.work.taskId }.toSet() } }
    val projectOptions = remember(invoiced, catalogs, projectScope, projectFilter) {
        invoiced.filterKeys { it in projectScope }.values.flatten().filter { it.work.projectId != null }.distinctBy { it.work.projectId }.mapNotNull { e ->
            val c = catalogs[e.accountId]
            c?.project(e.work.projectId)?.let { p -> com.timewatch.app.ui.components.PickerOption(p.id, c.client(p.clientId)?.let { "${p.name} · ${it.name}" } ?: p.name) }
        }.sortedBy { it.label.lowercase() }.let { opts ->
            // Keep what is picked, so it can be unpicked.
            opts + projectFilter.filter { id -> opts.none { it.id == id } }
                .mapNotNull { id -> catalogs.values.firstNotNullOfOrNull { it.project(id) }?.let { com.timewatch.app.ui.components.PickerOption(it.id, it.name) } }
        }
    }
    val taskOptions = remember(invoiced, catalogs, projectScope, projectFilter, taskFilter) {
        invoiced.filterKeys { it in projectScope }.values.flatten()
            .filter { it.work.taskId != null && (projectFilter.isEmpty() || it.work.projectId in projectFilter) }.distinctBy { it.work.taskId }.mapNotNull { e ->
            val c = catalogs[e.accountId]
            c?.task(e.work.taskId)?.let { t -> com.timewatch.app.ui.components.PickerOption(t.id, c.project(t.projectId)?.let { "${t.name} · ${it.name}" } ?: t.name) }
        }.sortedBy { it.label.lowercase() }.let { opts ->
            opts + taskFilter.filter { id -> opts.none { it.id == id } }
                .mapNotNull { id -> catalogs.values.firstNotNullOfOrNull { it.task(id) }?.let { com.timewatch.app.ui.components.PickerOption(it.id, it.name) } }
        }
    }
    val clientsWithInvoices = (inRange.mapNotNull { it.clientId } + clientFilter).distinct()
        .mapNotNull { id -> catalog.client(id)?.let { com.timewatch.app.ui.components.PickerOption(id, it.name) } }.sortedBy { it.label.lowercase() }
    val shown = invoices?.let { all ->
        sort.apply(
            all.filter { inv ->
                (from == null || to == null || inv.issuedOn in from..to) &&
                    (clientFilter.isEmpty() || inv.clientId in clientFilter) &&
                    (projectFilter.isEmpty() || projectsOf[inv.id].orEmpty().any { it in projectFilter }) &&
                    (taskFilter.isEmpty() || tasksOf[inv.id].orEmpty().any { it in taskFilter }) &&
                    (statusFilter.isEmpty() || (if (inv.paid) "Paid" else "Unpaid") in statusFilter) &&
                    (typeFilter.isEmpty() || (if (inv.showAmounts) "Invoice" else "Report") in typeFilter) &&
                    tools.matches(inv.number, catalog.client(inv.clientId)?.name, inv.note, inv.checkNumber, inv.paidNote)
            },
            descending,
        ) { catalog.client(it)?.name.orEmpty() }
    }
    val filtered = from != null || clientFilter.isNotEmpty() || projectFilter.isNotEmpty() || taskFilter.isNotEmpty() || statusFilter.isNotEmpty() || typeFilter.isNotEmpty() || sort != InvoiceSort.Date || !descending
    if (filtered || tools.query.isNotBlank()) tools.shown = true
    val sel = com.timewatch.app.ui.components.rememberListSelection("invoices")
    androidx.activity.compose.BackHandler(enabled = sel.active && com.timewatch.app.ui.LocalTabShown.current) { sel.clear() }
    val order = shown.orEmpty().map { it.id }
    // What the scroll slider's popup says for each invoice, following the sort.
    val scrollLabels: (Any) -> String? = { key ->
        shown?.firstOrNull { it.id == key }?.let { inv ->
            when (sort) {
                InvoiceSort.Date -> Fmt.date(inv.issuedOn)
                InvoiceSort.Number -> inv.number
                InvoiceSort.Client -> catalog.client(inv.clientId)?.name ?: "No client"
                InvoiceSort.Amount -> formatMoney((inv.totalCents ?: 0) + inv.itemsCents + inv.taxCents, settings.currency)
                InvoiceSort.Paid -> if (inv.paid) "Paid" else "Not paid"
            }
        }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val picked = invoices.orEmpty().filter { sel.has(it.id) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
    if (sel.active) {
        com.timewatch.app.ui.components.ListSelectionBar(sel.count, "selected", onClose = { sel.clear() }, onSelectAll = { sel.addAll(order) }) {
            val allPaid = picked.isNotEmpty() && picked.all { it.paid }
            androidx.compose.material3.TextButton(onClick = {
                val ids = picked.map { it.id }
                scope.launch { container.runAction { ids.forEach { container.invoices.setPaid(it, !allPaid) } } }
                sel.clear()
            }) { Text(if (allPaid) "Mark unpaid" else "Mark paid") }
            androidx.compose.material3.IconButton(onClick = { confirmDelete = true }) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Delete, contentDescription = "Delete selected")
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.pullToReveal(tools), state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Invoices", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    if (!tools.shown) androidx.compose.material3.IconButton(onClick = { tools.shown = true }) {
                        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Search, contentDescription = "Search and filter")
                    }
                }
            }
            if (tools.shown) item(key = "tools") {
                com.timewatch.app.ui.components.ListToolsPanel(
                    tools, "Search number, client, notes", filtered,
                    onClear = {
                        fromDay = null; toDay = null; clientFilter = emptyList(); projectFilter = emptyList(); taskFilter = emptyList(); statusFilter = emptyList(); typeFilter = emptyList(); sort = InvoiceSort.Date; descending = true
                    },
                    moreChips = {
                        com.timewatch.app.ui.components.CompanyFilterChip()
                        com.timewatch.app.ui.components.MultiFilterChip("Client", clientsWithInvoices, clientFilter) { clientFilter = it }
                        com.timewatch.app.ui.components.MultiFilterChip("Project", projectOptions, projectFilter) { projectFilter = it }
                        com.timewatch.app.ui.components.MultiFilterChip("Task", taskOptions, taskFilter) { taskFilter = it }
                        com.timewatch.app.ui.components.MultiFilterChip(
                            "Status", listOf(com.timewatch.app.ui.components.PickerOption("Unpaid", "Not paid"), com.timewatch.app.ui.components.PickerOption("Paid", "Paid")), statusFilter, searchable = false,
                        ) { statusFilter = it }
                        com.timewatch.app.ui.components.MultiFilterChip(
                            "Type", listOf(com.timewatch.app.ui.components.PickerOption("Invoice", "Invoices"), com.timewatch.app.ui.components.PickerOption("Report", "Reports")), typeFilter, searchable = false,
                        ) { typeFilter = it }
                    },
                ) {
                    androidx.compose.material3.FilterChip(
                        selected = from != null,
                        onClick = { pickRange = true },
                        leadingIcon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.DateRange, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text(if (from != null && to != null) "${Fmt.monthDay(from)} – ${Fmt.monthDay(to)}" else "Any date", maxLines = 1) },
                        trailingIcon = if (from != null) ({
                            androidx.compose.material3.Icon(
                                androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Any date",
                                modifier = Modifier.size(18.dp).clickable { fromDay = null; toDay = null },
                            )
                        }) else null,
                    )
                    com.timewatch.app.ui.components.SortChip(
                        InvoiceSort.entries.map { com.timewatch.app.ui.components.SortOption(it.name, it.label, it.descendingFirst) },
                        sort.name,
                        descending,
                        { o -> sort = InvoiceSort.valueOf(o.id); descending = o.descendingFirst },
                        { descending = !descending },
                    )
                }
            }
            val list = shown
            if (list != null && list.isEmpty()) {
                item {
                    Text(
                        if (invoices.orEmpty().isEmpty()) "No invoices yet. Tap + to make one from your recorded time, or select entries on the calendar and tap Invoice." else "No invoices match.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(list.orEmpty(), key = { it.id }) { invoice ->
                InvoiceRow(
                    invoice, catalog, settings.currency, expanded = open == invoice.id, selected = sel.has(invoice.id),
                    onLongClick = { sel.longPress(invoice.id) },
                ) { right ->
                    if (sel.active) sel.tap(invoice.id, right, order) else open = if (open == invoice.id) null else invoice.id
                }
                if (open == invoice.id && !sel.active) InvoiceDetails(invoice, catalog, settings.currency, vm, catalogVm)
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
        com.timewatch.app.ui.components.FastScroller(listState, Modifier.align(Alignment.TopEnd), scrollLabels)
        if (!sel.active) com.timewatch.app.ui.components.AddFab("New invoice", Modifier.align(Alignment.BottomEnd).padding(16.dp), onClick = { building = true })
    }
    }
    if (pickRange) {
        val today = kotlinx.datetime.Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date
        com.timewatch.app.ui.components.DateRangeDialog(
            initialFrom = from ?: today, initialTo = to ?: today,
            onPick = { a, b -> fromDay = a.toString(); toDay = b.toString(); pickRange = false },
            onDismiss = { pickRange = false },
        )
    }
    if (confirmDelete) {
        com.timewatch.app.ui.components.ConfirmDeleteDialog(
            title = "Delete ${sel.count} selected?",
            text = "They are removed from the history. Their entries stay, and go back to not invoiced, even if they were paid.",
            onConfirm = {
                confirmDelete = false
                val ids = sel.ids
                scope.launch { container.runAction { ids.forEach { container.invoices.delete(it) } } }
                sel.clear()
            },
            onDismiss = { confirmDelete = false },
        )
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
private fun InvoiceRow(
    invoice: Invoice,
    catalog: Catalog,
    currency: String,
    expanded: Boolean,
    selected: Boolean,
    onLongClick: () -> Unit,
    onTap: (right: Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
            .sideClickable(onLongClick, onTap),
    ) {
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
                (if (invoice.showAmounts) "" else "Report · ") + "${Fmt.date(invoice.issuedOn)} · ${invoice.worked.formatHoursMinutes()} · ${if (invoice.paid) "Paid" else "Not paid"}",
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
    var editNote by remember { mutableStateOf(false) }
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
        // The note is there paid or not.
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                invoice.paidNote.ifBlank { "No note" },
                style = MaterialTheme.typography.bodyMedium,
                color = if (invoice.paidNote.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { editNote = true }) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit note")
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
    if (editNote) {
        var note by remember { mutableStateOf(invoice.paidNote) }
        AlertDialog(
            onDismissRequest = { editNote = false },
            title = { Text("Note for ${invoice.number}") },
            text = { OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = {
                    editNote = false
                    scope.launch { container.runAction { container.invoices.setNote(invoice.id, note) } }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editNote = false }) { Text("Cancel") } },
        )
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
    var note by remember { mutableStateOf(invoice.paidNote) }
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

/** Order of the invoice list. */
private enum class InvoiceSort(val label: String, val descendingFirst: Boolean) {
    Date("Date", true), Number("Number", false), Client("Client", false), Amount("Amount", true), Paid("Status", false);

    /** Sorted by this, ascending or [descending]; ties go newest first. */
    fun apply(list: List<Invoice>, descending: Boolean, clientName: (String?) -> String): List<Invoice> {
        val newest = compareByDescending<Invoice> { it.issuedOn }.thenByDescending { it.number }
        val ascending: Comparator<Invoice> = when (this) {
            Date -> compareBy<Invoice> { it.issuedOn }.thenBy { it.number }
            // Numbers compare by their digits, so INV-10 comes after INV-9.
            Number -> compareBy<Invoice> { Regex("\\d+").findAll(it.number).lastOrNull()?.value?.toLongOrNull() ?: Long.MAX_VALUE }.thenBy { it.number }
            Client -> compareBy { clientName(it.clientId).ifBlank { "\uFFFF" }.lowercase() }
            Amount -> compareBy { (it.totalCents ?: 0) + it.itemsCents + it.taxCents }
            // Ascending: not paid first.
            Paid -> compareBy { it.paid }
        }
        return list.sortedWith((if (descending) ascending.reversed() else ascending).then(newest))
    }
}

/** Which invoices are listed; a client is also a choice ("client:<id>"). */
