package com.timewatch.app.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.height
import com.timewatch.app.ui.runAction
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.TimewatchApp
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.LocalDateSaver
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.DateRangeDialog
import com.timewatch.app.ui.components.FilterMenuChip
import com.timewatch.app.ui.components.PickerField
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.app.ui.components.color
import com.timewatch.app.ui.rememberNow
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.report.ExportOptions
import com.timewatch.shared.report.ReportBuilder
import com.timewatch.shared.report.TimeReport
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.time.Duration

enum class ReportPeriod(val label: String) {
    All("All"),
    Custom("Custom"),
}

private val ALL_TIME = com.timewatch.shared.time.TimeRange(
    kotlinx.datetime.Instant.parse("1970-01-01T00:00:00Z"),
    kotlinx.datetime.Instant.parse("2200-01-01T00:00:00Z"),
)

private const val ALL = "all"

/** An invoice opened for editing in [InvoiceBuilder]: its line items and entries as saved. */
data class InvoiceEdit(val invoice: com.timewatch.shared.model.Invoice, val extras: com.timewatch.shared.model.InvoiceExtras, val entryIds: List<String>)

/** Keeps the typed line items, tax and discount when the screen turns or Android closes the app. */
private val InvoiceExtrasSaver = androidx.compose.runtime.saveable.listSaver<com.timewatch.shared.model.InvoiceExtras, String>(
    save = { e ->
        listOf(e.taxRateId.orEmpty(), e.taxName, e.taxPercentThousandths?.toString().orEmpty(), e.taxOnTime.toString(), e.timeCents.toString(), e.adjustCents.toString()) +
            e.items.flatMap { listOf(it.description, it.quantityThousandths.toString(), it.unitCents.toString(), it.markupThousandths.toString(), it.taxable.toString()) }
    },
    restore = { l ->
        com.timewatch.shared.model.InvoiceExtras(
            items = l.drop(6).chunked(5).map { com.timewatch.shared.model.InvoiceItem(it[0], it[1].toLong(), it[2].toLong(), it[3].toLong(), it[4].toBoolean()) },
            taxRateId = l[0].ifEmpty { null }, taxName = l[1], taxPercentThousandths = l[2].toLongOrNull(), taxOnTime = l[3].toBoolean(),
            timeCents = l[4].toLong(), adjustCents = l[5].toLong(),
        )
    },
)

/**
 * Make a new invoice: pick a period, client and status, preview it, then save it to the history.
 * With [edit], changes that invoice instead: it starts with the invoice's own entries, items and settings.
 */
@Composable
fun InvoiceBuilder(onBack: () -> Unit, preset: com.timewatch.app.InvoiceRequest? = null, edit: InvoiceEdit? = null) {
    val editing = edit?.invoice
    val vm = appViewModel { EntriesViewModel(it) }
    val context = LocalContext.current
    val container = (context.applicationContext as TimewatchApp).container
    val catalogVm = appViewModel { CatalogViewModel(it) }
    val workingCatalog by catalogVm.working.collectAsStateWithLifecycle()
    val workingAccount by container.workingAccountId.collectAsStateWithLifecycle()
    val catalogs by container.catalogs.collectAsStateWithLifecycle()
    // An invoice being edited stays in its own company.
    val accountId = editing?.accountId ?: workingAccount
    val catalog = if (editing != null) catalogs[editing.accountId] ?: workingCatalog else workingCatalog
    val settings by vm.settings.collectAsStateWithLifecycle()
    val periods = remember(settings) { vm.periods }
    val now by rememberNow()
    val today = periods.dateOf(now)

    val editRange = editing?.let { i -> i.periodFrom?.let { f -> i.periodTo?.let { t -> f to t } } }
    var period by rememberSaveable { mutableStateOf(if (preset != null || editRange != null) ReportPeriod.Custom else ReportPeriod.All) }
    var customFrom by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(editRange?.first ?: preset?.from ?: periods.monthStart(today)) }
    var customTo by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(editRange?.second ?: preset?.to ?: today) }
    var clientId by rememberSaveable { mutableStateOf(if (editing != null) editing.clientId else preset?.clientId) }
    // Only these entries (picked on the calendar); null: every entry that matches.
    var onlyIds by rememberSaveable { mutableStateOf(edit?.entryIds ?: preset?.entryIds) }
    var projectId by rememberSaveable { mutableStateOf<String?>(null) }
    var taskId by rememberSaveable { mutableStateOf<String?>(null) }
    // New invoices are normally for work not invoiced yet.
    var status by rememberSaveable { mutableStateOf(if (preset != null || editing != null) ALL else BillingStatus.Unbilled.name) }
    var number by rememberSaveable { mutableStateOf(editing?.number.orEmpty()) }
    var issuedOn by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(editing?.issuedOn ?: today) }
    // The invoice's own note (payments have their own).
    var note by rememberSaveable { mutableStateOf(editing?.note.orEmpty()) }
    // Each company numbers its own invoices; switching company clears choices that belong to the other one.
    var numberFor by rememberSaveable { mutableStateOf(editing?.accountId) }
    LaunchedEffect(accountId) {
        if (numberFor != null && numberFor != accountId) { clientId = null; projectId = null; taskId = null; onlyIds = null; number = "" }
        if (number.isEmpty()) number = container.invoices.suggestNumber(accountId)
        numberFor = accountId
    }
    var confirmCreate by remember { mutableStateOf(false) }
    var dontAskAgain by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = com.timewatch.app.ui.LocalTabShown.current, onBack = onBack)
    var showAmounts by rememberSaveable { mutableStateOf(editing?.showAmounts ?: true) }
    // A "report" is an invoice without dollar amounts: saved and numbered the same, shown as a report.
    val kind = if (showAmounts) "Invoice" else "Report"
    var showNotes by rememberSaveable { mutableStateOf(editing?.showNotes ?: true) }
    var groupBy by rememberSaveable { mutableStateOf(editing?.groupBy ?: com.timewatch.shared.report.ReportGrouping.None) }
    var pickRange by remember { mutableStateOf(false) }
    var draftExtras by rememberSaveable(stateSaver = InvoiceExtrasSaver) { mutableStateOf(edit?.extras ?: com.timewatch.shared.model.InvoiceExtras()) }
    var editingEntry by remember { mutableStateOf<com.timewatch.shared.model.TimeEntry?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    // Custom loads from the start of the week so weekly overtime is counted correctly. Picked entries (or an
    // invoice's own) are found whatever their dates, which may have been changed since.
    val range = remember(period, customFrom, customTo, periods, onlyIds == null) {
        if (period == ReportPeriod.Custom && onlyIds == null) periods.dates(periods.weekStart(customFrom), customTo.plus(1, DateTimeUnit.DAY)) else ALL_TIME
    }
    // Null until loaded: nothing can be saved before that.
    val loaded by remember(range, editing) { if (editing != null) vm.observeAccount(editing.accountId, range) else vm.observeWorking(range) }
        .collectAsStateWithLifecycle<List<com.timewatch.shared.model.TimeEntry>?>(null)
    val entries = loaded.orEmpty()
    val clientName = catalog.client(clientId)?.name
    val matches = { e: com.timewatch.shared.model.TimeEntry ->
        // Running entries aren't finished, so neither they nor their pay go on an invoice.
        e.end != null &&
            (onlyIds == null || e.id in onlyIds.orEmpty()) &&
            (clientId == null || e.work.clientId == clientId) &&
            (projectId == null || e.work.projectId == projectId) &&
            (taskId == null || e.work.taskId == taskId) &&
            (status == ALL || e.billingStatus.name == status)
    }
    // "All": from the first to the last matching entry. Custom widens to hold every picked entry.
    val dates = entries.filter(matches).map { periods.dateOf(it.start) }
    val (from, to) = when {
        period != ReportPeriod.Custom -> (dates.minOrNull() ?: today) to (dates.maxOrNull() ?: today)
        onlyIds == null || dates.isEmpty() -> customFrom to customTo
        else -> minOf(customFrom, dates.min()) to maxOf(customTo, dates.max())
    }
    val sheet = remember(entries, now, catalog) { vm.timesheet(entries, now, catalog) }
    val worked = remember(sheet, from, to, clientId, projectId, taskId, status, periods, number, onlyIds) {
        ReportBuilder.build(sheet, from, to, catalog, clientName, wholeEntries = true, filter = matches).copy(invoiceNumber = number.trim().ifEmpty { null })
    }
    val invoiceIds = worked.rows.map { it.entryId }
    // What the time comes to. An invoice being edited keeps the amount it was saved with while its
    // entries stay the same (imported invoices often have entries without rates); changing the
    // entries works it out again, and so does asking for it (the entries themselves may have been edited).
    val savedIds = remember(edit) { edit?.entryIds?.toSet() }
    var recalculate by rememberSaveable { mutableStateOf(false) }
    val sameEntries = edit != null && invoiceIds.toSet() == savedIds
    val timeCents = if (sameEntries && !recalculate) editing?.timeCents else worked.totalAmountCents
    val report = worked.copy(totalAmountCents = timeCents)
    // The line items and tax, with this time (taxed when the tax applies to time).
    val extras = draftExtras.copy(timeCents = timeCents ?: 0)
    val templates by container.invoiceTemplates.collectAsStateWithLifecycle()
    val options = settings.exportOptions(templates[accountId] ?: com.timewatch.shared.model.InvoiceTemplate(), showAmounts, showNotes, extras, catalog.client(clientId)?.contact ?: com.timewatch.shared.model.ContactInfo(), issuedOn, groupBy)
    val canExport = report.rows.isNotEmpty() || extras.items.isNotEmpty()
    fun create() {
        scope.launch {
            val ok = container.runAction {
                if (editing != null) container.invoices.update(
                    editing.id, clientId, number, issuedOn, from, to, invoiceIds,
                    report.total, timeCents, showAmounts, showNotes, extras, groupBy, note,
                ) else container.invoices.create(
                    accountId, clientId, number, issuedOn, from, to, invoiceIds,
                    report.total, timeCents, showAmounts, showNotes, extras, groupBy, note,
                )
            }
            if (ok) {
                container.showMessage("$kind ${number.trim()} ${if (editing != null) "saved" else "created"}")
                onBack()
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to invoices") }
                Text(if (editing != null) "Edit ${kind.lowercase()} ${editing.number}" else "New invoice", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.Settings, contentDescription = "Invoice settings") }
            }
        }
        // An invoice is for one company; shown only when there is more than one.
        if (editing == null) item { com.timewatch.app.ui.components.CompanyFilterChip(allowAll = false) }
        onlyIds?.let { ids ->
            item {
                FilterChip(
                    selected = true,
                    onClick = { onlyIds = null },
                    label = { Text("Only the ${ids.size} ${if (ids.size == 1) "entry" else "entries"} ${if (editing != null) "on this invoice" else "picked on the calendar"}") },
                    trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Use every matching entry", Modifier.size(18.dp)) },
                )
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ReportPeriod.entries) { p ->
                    FilterChip(
                        selected = p == period,
                        onClick = {
                            period = p
                            if (p == ReportPeriod.Custom) pickRange = true
                        },
                        leadingIcon = if (p == ReportPeriod.Custom) ({ Icon(Icons.Filled.DateRange, null, Modifier.size(18.dp)) }) else null,
                        label = { Text(if (p == ReportPeriod.Custom && period == p) "${Fmt.monthDay(from)} – ${Fmt.monthDay(to)}" else p.label) },
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PickerField(
                    label = "Client",
                    options = catalog.activeClients.map { PickerOption(it.id, it.name) },
                    selectedLabel = clientName,
                    onSelect = { id ->
                        clientId = id
                        // Keep the project only if it belongs to the new client.
                        if (id != null && catalog.project(projectId)?.clientId.let { it != null && it != id }) { projectId = null; taskId = null }
                    },
                    noneLabel = "All clients",
                    modifier = Modifier.weight(1f),
                )
                FilterMenuChip(
                    "Status",
                    listOf(PickerOption(ALL, "All")) + BillingStatus.entries.map { PickerOption(it.name, it.label) },
                    status,
                    { status = it ?: ALL },
                    allLabel = null,
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PickerField(
                    label = "Project",
                    options = catalog.projectsFor(clientId).map { PickerOption(it.id, it.name) },
                    selectedLabel = catalog.project(projectId)?.name,
                    onSelect = { id ->
                        projectId = id
                        catalog.project(id)?.clientId?.let { clientId = it }
                        if (catalog.task(taskId)?.projectId.let { it != null && it != id }) taskId = null
                    },
                    noneLabel = "All projects",
                    modifier = Modifier.weight(1f),
                )
                PickerField(
                    label = "Task",
                    options = (if (projectId == null) catalog.activeTasks else catalog.tasksFor(projectId)).map { PickerOption(it.id, it.name) },
                    selectedLabel = catalog.task(taskId)?.name,
                    onSelect = { id ->
                        taskId = id
                        catalog.task(id)?.projectId?.let { p -> projectId = p; catalog.project(p)?.clientId?.let { clientId = it } }
                    },
                    noneLabel = "All tasks",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item { SummaryCard(report, timeCents, from, to, settings.currency, extras) }
        val nowCents = worked.totalAmountCents
        if (sameEntries && !recalculate && nowCents != null && nowCents != timeCents) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "The entries now come to ${formatMoney(nowCents, settings.currency)}. The invoice keeps ${timeCents?.let { formatMoney(it, settings.currency) } ?: "no amount"} for time.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { recalculate = true }) { Text("Use ${formatMoney(nowCents, settings.currency)}") }
            }
        }
        item { InvoiceItemsCard(extras, timeCents ?: 0, catalog, catalogVm, settings.currency) { draftExtras = it } }
        item {
            Column {
                OptionRow(if (showAmounts) "Invoice, with dollar amounts" else "Report, no dollar amounts", showAmounts) { showAmounts = it }
                OptionRow("Show notes", showNotes) { showNotes = it }
                PickerField(
                    label = "Group by (each section gets a subtotal)",
                    options = com.timewatch.shared.report.ReportGrouping.entries.map { PickerOption(it.name, it.label) },
                    selectedLabel = groupBy.label,
                    selectedId = groupBy.name,
                    onSelect = { groupBy = com.timewatch.shared.report.ReportGrouping.of(it) },
                    noneLabel = null,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                )
                if (showAmounts) {
                    TaxPicker(extras, catalog, catalogVm, accountId) { draftExtras = it }
                    if (extras.taxPercentThousandths != null) OptionRow("Tax applies to time", extras.taxOnTime) { draftExtras = draftExtras.copy(taxOnTime = it) }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { ReportExporter.sharePdf(context, report, settings.currency, options, container::showMessage) },
                    enabled = canExport,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("PDF")
                }
                OutlinedButton(
                    onClick = { ReportExporter.shareCsv(context, report, settings.currency, options, container::showMessage) },
                    enabled = canExport,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Description, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("CSV")
                }
                OutlinedButton(
                    onClick = { ReportExporter.print(context, report, settings.currency, options, container::showMessage) },
                    enabled = canExport,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) { Icon(Icons.Filled.Print, contentDescription = "Print") }
            }
        }
        item {
            OutlinedTextField(
                note, { note = it },
                label = { Text("Note (kept with the ${kind.lowercase()}, not printed)") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item { com.timewatch.app.ui.components.DateBox("$kind date", issuedOn, { issuedOn = it }, Modifier.fillMaxWidth()) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    number, { number = it },
                    label = { Text("$kind number") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { if (settings.confirmInvoice && editing == null) confirmCreate = true else create() },
                    enabled = loaded != null && (invoiceIds.isNotEmpty() || extras.items.isNotEmpty()) && number.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(containerColor = BillingStatus.Invoiced.color(), contentColor = Color.Black),
                    modifier = Modifier.height(56.dp),
                ) { Text(if (editing != null) "Save" else "Create ${kind.lowercase()}") }
            }
        }
        item { Text("Preview", style = MaterialTheme.typography.titleMedium) }
        item { PdfPreview(report, settings.currency, options) }
        // The entries that go on this invoice.
        val onInvoice = invoiceIds.toSet().let { ids -> entries.filter { it.id in ids }.sortedBy { it.start } }
        item { Text("Entries on this invoice (${onInvoice.size})", style = MaterialTheme.typography.titleMedium) }
        if (onInvoice.isEmpty()) {
            item { Text("No finished entries match.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(onInvoice, key = { it.id }) { entry ->
            com.timewatch.app.ui.components.EntryRow(
                com.timewatch.app.ui.EntryItem.of(entry, sheet), periods.timeZone, catalog, settings.currency, showDate = true,
                onClick = { editingEntry = entry },
            )
        }
    }

    editingEntry?.let {
        com.timewatch.app.ui.components.EntryEditor(
            com.timewatch.app.ui.components.EditTarget.Existing(it), vm, catalogVm, catalog, settings.currency, periods.timeZone,
            onClose = { editingEntry = null },
        )
    }
    if (showSettings) InvoiceSettingsDialog(container, accountId) { showSettings = false }

    if (pickRange) {
        DateRangeDialog(
            initialFrom = customFrom,
            initialTo = customTo,
            onPick = { start, end ->
                customFrom = start
                customTo = end
            },
            onDismiss = { pickRange = false },
        )
    }

    if (confirmCreate) {
        AlertDialog(
            onDismissRequest = { confirmCreate = false },
            title = { Text("Create ${kind.lowercase()} ${number.trim()}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${invoiceIds.size} ${if (invoiceIds.size == 1) "entry" else "entries"} (${Fmt.date(from)} – ${Fmt.date(to)}${clientName?.let { ", $it" }.orEmpty()}) " +
                        "will be saved on this ${kind.lowercase()} and marked invoiced. Paid entries stay paid. You can share the PDF from the invoice list.",
                    )
                    if (!extras.isEmpty) Text(
                        "Plus ${extras.describe(settings.currency)}. Total ${formatMoney(extras.totalCents, settings.currency)}.",
                    )
                    Row(
                        Modifier.fillMaxWidth().toggleable(dontAskAgain, role = Role.Checkbox, onValueChange = { dontAskAgain = it }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Checkbox(checked = dontAskAgain, onCheckedChange = null)
                        Text("Don't show this again", modifier = Modifier.padding(start = 8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCreate = false
                    if (dontAskAgain) container.settings.update { it.copy(confirmInvoice = false) }
                    create()
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { confirmCreate = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SummaryCard(report: TimeReport, timeCents: Long?, from: LocalDate, to: LocalDate, currency: String, extras: com.timewatch.shared.model.InvoiceExtras) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${Fmt.date(from)} – ${Fmt.date(to)}", style = MaterialTheme.typography.titleMedium)
            Text(
                "${report.total.formatHm()}  (${report.total.formatDecimalHours()} h)",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            // The invoice total: time plus line items and tax, with the parts underneath when there are items.
            if (timeCents != null || !extras.isEmpty) {
                val time = timeCents ?: 0
                Text(
                    formatMoney(extras.copy(timeCents = time).totalCents, currency),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (!extras.isEmpty) {
                    Text(
                        buildString {
                            append("Time ${formatMoney(time, currency)}")
                            if (extras.items.isNotEmpty()) append(" · Items ${formatMoney(extras.itemsCents, currency)}")
                            if (extras.taxCents != 0L) append(" · Tax ${formatMoney(extras.taxCents, currency)}")
                            if (extras.adjustCents != 0L) append(" · ${extras.copy(timeCents = time).adjustLabel()} ${formatMoney(extras.adjustCents, currency)}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (report.overtime > Duration.ZERO) {
                Text("Includes ${report.overtime.formatHm()} overtime", color = MaterialTheme.colorScheme.tertiary)
            }
            Text(
                "${plural(report.daysWorked, "day")} worked · ${plural(report.rows.size, "entry", "entries")}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OptionRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Renders the PDF exactly as it will be exported. Re-renders only when the report or options change. */
@Composable
fun PdfPreview(report: TimeReport, currency: String, options: ExportOptions) {
    val context = LocalContext.current
    var preview by remember { mutableStateOf<PdfPreviewPages?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(report, currency, options, Fmt.hour24) {
        try {
            preview = withContext(Dispatchers.IO) { ReportExporter.renderPreview(context, report, currency, options, widthPx = 1000) }
            failed = false
        } catch (e: Exception) {
            android.util.Log.e("Timewatch", "Preview failed", e)
            failed = true
        }
    }
    val current = preview
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            failed -> Text("Couldn't show the preview.", color = MaterialTheme.colorScheme.error)
            current == null -> Text("Preparing preview…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                current.pages.forEach { bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Invoice preview page",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), RectangleShape),
                    )
                }
                if (current.pageCount > current.pages.size) {
                    Text(
                        "+ ${current.pageCount - current.pages.size} more page${if (current.pageCount - current.pages.size == 1) "" else "s"} in the export",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
