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
import com.timewatch.shared.model.InvoicePayment
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.report.ExportOptions
import com.timewatch.shared.report.ReportBuilder
import com.timewatch.shared.report.TimeReport
import com.timewatch.shared.time.formatHoursMinutes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.plus

/** Invoices tab: the invoice history, newest first. + makes a new invoice. */
@Composable
fun InvoicesScreen() {
    var building by rememberSaveable { mutableStateOf(false) }
    val requestContainer = (LocalContext.current.applicationContext as TimewatchApp).container
    val request by requestContainer.invoiceRequests.collectAsStateWithLifecycle()
    // Entries picked on the calendar: a fresh builder preset with them.
    var preset by rememberSaveable(stateSaver = InvoiceRequestSaver) { mutableStateOf<com.timewatch.app.InvoiceRequest?>(null) }
    LaunchedEffect(request) {
        request?.let { preset = it; building = true; requestContainer.invoiceRequests.value = null }
    }
    // An invoice being edited, in the same screen as a new one.
    // Only its id is kept when the screen turns; what was typed is kept by the builder itself.
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingInvoice by remember { mutableStateOf<InvoiceEdit?>(null) }
    LaunchedEffect(editingId) {
        val id = editingId
        if (id == null) editingInvoice = null
        else {
            var found: InvoiceEdit? = null
            requestContainer.runAction {
                val invoice = requestContainer.invoices.get(id) ?: return@runAction
                val taxes = requestContainer.catalogs.first { it.isNotEmpty() }[invoice.accountId]
                val extras = requestContainer.invoices.extras(invoice, taxes?.taxRate(invoice.taxRateId)?.name.orEmpty())
                found = InvoiceEdit(invoice, extras, requestContainer.invoices.entryIds(id))
            }
            if (found == null) editingId = null else editingInvoice = found
        }
    }
    editingId?.let { id ->
        editingInvoice?.takeIf { it.invoice.id == id }?.let { edit -> key(id) { InvoiceBuilder(edit = edit, onBack = { editingId = null }) } }
        return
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
                    tools.matches(inv.number, catalog.client(inv.clientId)?.name, inv.note, inv.checkNumber, inv.paymentText)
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
                InvoiceSort.Amount -> formatMoney(inv.totalCents ?: 0, settings.currency)
                InvoiceSort.Paid -> if (inv.paid) "Paid" else "Not paid"
            }
        }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val picked = invoices.orEmpty().filter { sel.has(it.id) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmUnpay by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
    if (sel.active) {
        com.timewatch.app.ui.components.ListSelectionBar(sel.count, "selected", onClose = { sel.clear() }, onSelectAll = { sel.addAll(order) }) {
            val allPaid = picked.isNotEmpty() && picked.all { it.paid }
            androidx.compose.material3.TextButton(onClick = {
                if (allPaid) confirmUnpay = true else {
                    // Each one gets a payment for what it still owes, dated today.
                    val ids = picked.map { it.id }
                    val today = kotlinx.datetime.Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date
                    scope.launch { container.runAction { ids.forEach { container.invoices.payInFull(it, today) } } }
                    sel.clear()
                }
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
                if (open == invoice.id && !sel.active) InvoiceDetails(invoice, catalog, settings.currency, vm, catalogVm) { editingId = invoice.id }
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
    if (confirmUnpay) {
        com.timewatch.app.ui.components.ConfirmDeleteDialog(
            title = "Mark ${sel.count} selected unpaid?",
            text = "Their payments are removed, and their entries go back to invoiced.",
            deleteLabel = "Mark unpaid",
            onConfirm = {
                confirmUnpay = false
                val ids = sel.ids
                scope.launch { container.runAction { ids.forEach { container.invoices.clearPayments(it) } } }
                sel.clear()
            },
            onDismiss = { confirmUnpay = false },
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
                (if (invoice.showAmounts) "" else "Report · ") + "${Fmt.date(invoice.issuedOn)} · ${invoice.worked.formatHoursMinutes()} · ${when { invoice.paid -> "Paid"; invoice.partlyPaid -> "${formatMoney(invoice.dueCents, currency)} due"; else -> "Not paid" }}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ExpandArrow(expanded, Modifier.align(Alignment.CenterVertically).padding(horizontal = 12.dp))
    }
}

/**
 * Under an opened invoice: pay / edit / PDF / print / delete, its note, its payments, its line items,
 * then the PDF preview and its entries, each folded until opened.
 */
@Composable
private fun InvoiceDetails(
    invoice: Invoice,
    catalog: Catalog,
    currency: String,
    vm: EntriesViewModel,
    catalogVm: CatalogViewModel,
    onEdit: () -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as TimewatchApp).container
    val scope = rememberCoroutineScope()
    val entries by remember(invoice.id) { container.invoices.observeEntries(invoice.id) }.collectAsStateWithLifecycle(emptyList())
    val payments by remember(invoice.id) { container.invoices.observePayments(invoice.id) }.collectAsStateWithLifecycle(emptyList())
    val now by rememberNow()
    val periods = vm.periods
    // Weekly overtime depends on the rest of the week's work, on this invoice or not, so that is loaded too.
    val span = remember(entries, periods) {
        val days = entries.map { periods.dateOf(it.start) }
        if (days.isEmpty()) null else periods.dates(periods.weekStart(days.min()), days.max().plus(1, kotlinx.datetime.DateTimeUnit.DAY))
    }
    val around by remember(invoice.accountId, span) { span?.let { vm.observeAccount(invoice.accountId, it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()) }
        .collectAsStateWithLifecycle(emptyList())
    val sheet = remember(entries, around, now, catalog) {
        val own = entries.map { it.id }.toSet()
        vm.timesheet(around.filter { it.id !in own } + entries, now, catalog)
    }
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showPreview by rememberSaveable(invoice.id) { mutableStateOf(false) }
    var showEntries by rememberSaveable(invoice.id) { mutableStateOf(false) }
    // A new payment (null payment) or one being changed.
    var paying by remember { mutableStateOf<PaymentTarget?>(null) }
    var editNote by remember { mutableStateOf(false) }
    val current = remember(entries, invoice, catalog, sheet) { invoiceReport(invoice, entries, catalog, sheet) }
    // The PDF says what the invoice says, even if its entries were edited since.
    val report = current.copy(totalAmountCents = invoice.timeCents ?: current.totalAmountCents)
    var extras by remember { mutableStateOf(com.timewatch.shared.model.InvoiceExtras()) }
    LaunchedEffect(invoice) { extras = container.invoices.extras(invoice, catalog.taxRate(invoice.taxRateId)?.name.orEmpty()) }
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val templates by container.invoiceTemplates.collectAsStateWithLifecycle()
    val options = settings.exportOptions(templates[invoice.accountId] ?: com.timewatch.shared.model.InvoiceTemplate(), invoice.showAmounts, invoice.showNotes, extras, catalog.client(invoice.clientId)?.contact ?: com.timewatch.shared.model.ContactInfo(), invoice.issuedOn, invoice.groupBy)

    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { paying = PaymentTarget(null) },
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(containerColor = BillingStatus.Paid.color(), contentColor = Color.Black),
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.weight(1f),
            ) { Text("Add payment", maxLines = 1) }
            OutlinedButton(
                onClick = onEdit,
                shape = MaterialTheme.shapes.small,
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Edit")
            }
            IconButton(onClick = { ReportExporter.sharePdf(context, report, currency, options, container::showMessage) }) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = "Share PDF")
            }
            IconButton(onClick = { ReportExporter.print(context, report, currency, options, container::showMessage) }) {
                Icon(Icons.Filled.Print, contentDescription = "Print invoice")
            }
            IconButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete invoice", tint = MaterialTheme.colorScheme.error)
            }
        }
        // The invoice's own note, there paid or not.
        Row(Modifier.fillMaxWidth().clickable { editNote = true }.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                invoice.note.ifBlank { "No note" },
                style = MaterialTheme.typography.bodyMedium,
                color = if (invoice.note.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { editNote = true }) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit note")
            }
        }

        val entriesNow = current.totalAmountCents
        if (invoice.showAmounts && !invoice.paid && entries.isNotEmpty() && entriesNow != null && invoice.timeCents != null && entriesNow != invoice.timeCents) {
            Text(
                "Its entries now come to ${formatMoney(entriesNow, currency)}, but the invoice says ${formatMoney(invoice.timeCents ?: 0, currency)} for time. Tap Edit to change it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }

        // ---- Payments
        val total = invoice.totalCents ?: 0
        Text(
            when {
                payments.isEmpty() -> "No payments yet"
                invoice.paid -> "Paid in full · ${formatMoney(invoice.paidCents, currency)}" +
                    if (invoice.dueCents < 0) " (${formatMoney(-invoice.dueCents, currency)} over)" else ""
                else -> "Paid ${formatMoney(invoice.paidCents, currency)} of ${formatMoney(total, currency)} · ${formatMoney(invoice.dueCents, currency)} due"
            },
            style = MaterialTheme.typography.titleSmall,
            color = if (invoice.paid) BillingStatus.Paid.color() else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        payments.forEach { p ->
            Row(
                Modifier.fillMaxWidth().clickable { paying = PaymentTarget(p) }.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        listOfNotNull(Fmt.date(p.paidOn), p.checkNumber.takeIf { it.isNotBlank() }?.let { "Check #$it" }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (p.note.isNotBlank()) Text(p.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(formatMoney(p.amountCents, currency), fontWeight = FontWeight.SemiBold)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.padding(top = 4.dp))

        // ---- Line items, tax and discount
        extras.items.forEach { item ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    "${item.description} · ${com.timewatch.shared.model.formatThousandths(item.quantityThousandths)} × ${formatMoney(item.markedUpUnitCents, currency)}" +
                        if (item.taxable) " · taxable" else "",
                    modifier = Modifier.weight(1f),
                )
                Text(formatMoney(item.amountCents, currency), fontWeight = FontWeight.SemiBold)
            }
        }
        if (invoice.taxCents > 0) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(extras.taxLabel(), modifier = Modifier.weight(1f))
                Text(formatMoney(invoice.taxCents, currency), fontWeight = FontWeight.SemiBold)
            }
        }
        if (invoice.adjustCents != 0L) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(extras.adjustLabel(), modifier = Modifier.weight(1f))
                Text(formatMoney(invoice.adjustCents, currency), fontWeight = FontWeight.SemiBold)
            }
        }

        // ---- PDF, then entries; both folded until opened.
        FoldHeading("PDF preview", showPreview) { showPreview = !showPreview }
        if (showPreview) Box(Modifier.padding(12.dp)) { PdfPreview(report, currency, options) }
        FoldHeading("Entries · ${entries.size}", showEntries) { showEntries = !showEntries }
        if (showEntries) {
            if (entries.isEmpty()) {
                Text("No entries are linked to this invoice.", modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            entries.forEach { entry ->
                EntryRow(
                    EntryItem.of(entry, sheet), periods.timeZone, catalog, currency, showDate = true,
                    onClick = { editing = EditTarget.Existing(entry) },
                )
            }
        }
    }

    editing?.let { EntryEditor(it, vm, catalogVm, catalog, currency, periods.timeZone, onClose = { editing = null }) }
    paying?.let { target ->
        PaymentDialog(
            invoice, target.payment, currency,
            onDismiss = { paying = null },
            onSave = { amount, date, check, note ->
                paying = null
                scope.launch {
                    container.runAction {
                        val p = target.payment
                        if (p == null) container.invoices.addPayment(invoice.id, amount, date, check, note)
                        else container.invoices.updatePayment(p.id, amount, date, check, note)
                    }
                }
            },
            onDelete = target.payment?.let { p ->
                {
                    paying = null
                    scope.launch { container.runAction { container.invoices.deletePayment(p.id) } }
                }
            },
        )
    }
    if (editNote) {
        var note by remember { mutableStateOf(invoice.note) }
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
            text = "It is removed from the history with its payments. Its entries stay, and go back to not invoiced, even if they were paid.",
            onConfirm = {
                confirmDelete = false
                scope.launch { container.runAction { container.invoices.delete(invoice.id) } }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** A payment dialog's subject: a new payment, or [payment] being changed. */
private data class PaymentTarget(val payment: InvoicePayment?)

/** A heading that folds what is under it: right arrow while folded, down while open. */
@Composable
private fun FoldHeading(title: String, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        ExpandArrow(open)
    }
}

/** Keeps the entries picked on the calendar when the screen turns. */
private val InvoiceRequestSaver = androidx.compose.runtime.saveable.listSaver<com.timewatch.app.InvoiceRequest?, String>(
    save = { r -> if (r == null) emptyList() else listOf(r.clientId.orEmpty(), r.from.toString(), r.to.toString()) + r.entryIds },
    restore = { l -> if (l.isEmpty()) null else com.timewatch.app.InvoiceRequest(l.drop(3), l[0].ifEmpty { null }, LocalDate.parse(l[1]), LocalDate.parse(l[2])) },
)

/** The invoice as a report (for the PDF): its entries, each in full, over its period. [sheet] may hold other work too. */
private fun invoiceReport(invoice: Invoice, entries: List<TimeEntry>, catalog: Catalog, sheet: com.timewatch.shared.pay.Timesheet): TimeReport {
    val ids = entries.map { it.id }.toSet()
    if (entries.isEmpty()) {
        // Line items only.
        val day = invoice.periodFrom ?: invoice.issuedOn
        return ReportBuilder.build(sheet, day, invoice.periodTo ?: day, catalog, catalog.client(invoice.clientId)?.name, wholeEntries = true) { it.id in ids }.copy(invoiceNumber = invoice.number)
    }
    // Dates may have been edited since, so the period widens to hold them all.
    val dates = entries.map { sheet.periods.dateOf(it.start) }
    val from = minOf(invoice.periodFrom ?: dates.min(), dates.min())
    val to = maxOf(invoice.periodTo ?: dates.max(), dates.max())
    return ReportBuilder.build(sheet, from, to, catalog, catalog.client(invoice.clientId)?.name, wholeEntries = true) { it.id in ids }.copy(invoiceNumber = invoice.number)
}

/**
 * Records a payment toward [invoice], or changes [payment]. All fills in what is left to pay
 * (the whole total when nothing is paid yet). Save is greyed out until the amount is a valid number.
 */
@Composable
private fun PaymentDialog(
    invoice: Invoice,
    payment: InvoicePayment?,
    currency: String,
    onDismiss: () -> Unit,
    onSave: (amountCents: Long, paidOn: kotlinx.datetime.LocalDate, check: String, note: String) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val today = kotlinx.datetime.Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date
    var amount by remember { mutableStateOf(payment?.let { centsText(it.amountCents) }.orEmpty()) }
    var date by remember { mutableStateOf(payment?.paidOn ?: today) }
    var check by remember { mutableStateOf(payment?.checkNumber.orEmpty()) }
    var note by remember { mutableStateOf(payment?.note.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    // What is left to pay, counting this payment as not made yet.
    val left = maxOf(0L, invoice.dueCents + (payment?.amountCents ?: 0))
    val cents = com.timewatch.shared.money.parseMoneyToCents(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (payment == null) "Payment for ${invoice.number}" else "Change payment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        amount, { amount = it },
                        label = { Text("Amount paid") },
                        prefix = { Text(currency) },
                        singleLine = true,
                        isError = amount.isNotBlank() && cents == null,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = { amount = centsText(left) },
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.height(56.dp).padding(top = 6.dp),
                    ) { Text("All") }
                }
                Text(
                    "${formatMoney(left, currency)} left to pay of ${formatMoney(invoice.totalCents ?: 0, currency)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DateBox("Paid on", date, { date = it }, Modifier.fillMaxWidth())
                OutlinedTextField(check, { check = it }, label = { Text("Check number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Payment note") }, modifier = Modifier.fillMaxWidth())
                Text(
                    "Once the payments add up to the total, the invoice and its entries are marked paid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { cents?.let { onSave(it, date, check, note) } }, enabled = cents != null) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
    if (confirmDelete && onDelete != null) {
        com.timewatch.app.ui.components.ConfirmDeleteDialog(
            title = "Delete this payment?",
            text = "If the rest don't add up to the total, the invoice goes back to not paid.",
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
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
            Amount -> compareBy { it.totalCents ?: 0 }
            // Ascending: not paid first.
            Paid -> compareBy { it.paid }
        }
        return list.sortedWith((if (descending) ascending.reversed() else ascending).then(newest))
    }
}

/** Which invoices are listed; a client is also a choice ("client:<id>"). */
