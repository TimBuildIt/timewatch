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
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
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
    ThisWeek("This week"),
    LastWeek("Last week"),
    ThisMonth("This month"),
    LastMonth("Last month"),
    ThisYear("This year"),
    Custom("Custom"),
}

/** Inclusive local-date bounds of a preset period. */
private fun ReportPeriod.dates(periods: Periods, today: LocalDate): Pair<LocalDate, LocalDate> = when (this) {
    ReportPeriod.ThisWeek -> periods.weekStart(today).let { it to it.plus(6, DateTimeUnit.DAY) }
    ReportPeriod.LastWeek -> periods.weekStart(today).minus(1, DateTimeUnit.WEEK).let { it to it.plus(6, DateTimeUnit.DAY) }
    ReportPeriod.ThisMonth -> periods.monthStart(today).let { it to it.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY) }
    ReportPeriod.LastMonth -> periods.monthStart(today).minus(1, DateTimeUnit.MONTH).let { it to it.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY) }
    ReportPeriod.ThisYear -> LocalDate(today.year, 1, 1) to LocalDate(today.year, 12, 31)
    ReportPeriod.Custom -> today to today
}

private const val ALL = "all"

/** Make a new invoice: pick a period, client and status, preview it, then save it to the history. */
@Composable
fun InvoiceBuilder(onBack: () -> Unit) {
    val vm = appViewModel { EntriesViewModel(it) }
    val context = LocalContext.current
    val container = (context.applicationContext as TimewatchApp).container
    val catalogVm = appViewModel { CatalogViewModel(it) }
    val catalog by catalogVm.catalog.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val periods = remember(settings) { vm.periods }
    val now by rememberNow()
    val today = periods.dateOf(now)

    var period by rememberSaveable { mutableStateOf(ReportPeriod.ThisWeek) }
    var customFrom by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(periods.monthStart(today)) }
    var customTo by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(today) }
    var clientId by rememberSaveable { mutableStateOf<String?>(null) }
    // New invoices are normally for work not invoiced yet.
    var status by rememberSaveable { mutableStateOf(BillingStatus.Unbilled.name) }
    var number by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { if (number.isEmpty()) number = container.invoices.suggestNumber(container.accountId) }
    var confirmCreate by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)
    var showAmounts by rememberSaveable { mutableStateOf(true) }
    var showNotes by rememberSaveable { mutableStateOf(true) }
    var pickRange by remember { mutableStateOf(false) }

    val (from, to) = if (period == ReportPeriod.Custom) customFrom to customTo else period.dates(periods, today)
    // From the start of the week so weekly overtime is counted correctly.
    val range = remember(from, to, periods) { periods.dates(periods.weekStart(from), to.plus(1, DateTimeUnit.DAY)) }
    val entries by remember(range) { vm.observe(range) }.collectAsStateWithLifecycle(emptyList())
    val clientName = catalog.client(clientId)?.name
    val report = remember(entries, from, to, now, catalog, clientId, status, periods, number) {
        val sheet = vm.timesheet(entries, now, catalog)
        ReportBuilder.build(sheet, from, to, catalog, clientName) { e ->
            (clientId == null || e.work.clientId == clientId) && (status == ALL || e.billingStatus.name == status)
        }.copy(invoiceNumber = number.trim().ifEmpty { null })
    }
    // Running entries aren't finished, so they never go on an invoice.
    val invoiceIds = report.rows.filter { it.end != null }.map { it.entryId }
    val options = ExportOptions(showAmounts = showAmounts, showNotes = showNotes)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to invoices") }
                Text("New invoice", style = MaterialTheme.typography.headlineSmall)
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
                    onSelect = { clientId = it },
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
        item { SummaryCard(report, from, to, settings.currency) }
        item {
            Column {
                OptionRow("Show dollar amounts", showAmounts) { showAmounts = it }
                OptionRow("Show notes column", showNotes) { showNotes = it }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { ReportExporter.sharePdf(context, report, settings.currency, options, container::showMessage) },
                    enabled = report.rows.isNotEmpty(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Export PDF")
                }
                OutlinedButton(
                    onClick = { ReportExporter.shareCsv(context, report, settings.currency, options, container::showMessage) },
                    enabled = report.rows.isNotEmpty(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Description, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Export CSV")
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    number, { number = it },
                    label = { Text("Invoice number") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { confirmCreate = true },
                    enabled = invoiceIds.isNotEmpty() && number.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(containerColor = BillingStatus.Invoiced.color(), contentColor = Color.Black),
                    modifier = Modifier.height(56.dp),
                ) { Text("Create invoice") }
            }
        }
        item { Text("Preview", style = MaterialTheme.typography.titleMedium) }
        item { PdfPreview(report, settings.currency, options) }
        item { Text("Daily breakdown", style = MaterialTheme.typography.titleMedium) }
        val workedDays = report.days.filter { it.worked > Duration.ZERO }
        if (workedDays.isEmpty()) {
            item { Text("No time recorded in this period.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(workedDays, key = { it.date.toString() }) { day ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(Fmt.dayLong(day.date), modifier = Modifier.weight(1f))
                Text(day.worked.formatHm(), fontWeight = FontWeight.SemiBold)
            }
        }
    }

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
            title = { Text("Create invoice ${number.trim()}?") },
            text = {
                Text(
                    "${invoiceIds.size} ${if (invoiceIds.size == 1) "entry" else "entries"} (${Fmt.date(from)} – ${Fmt.date(to)}${clientName?.let { ", $it" }.orEmpty()}) " +
                        "will be saved on this invoice and marked invoiced. Paid entries stay paid. You can share the PDF from the invoice list.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCreate = false
                    scope.launch {
                        val ok = container.runAction {
                            container.invoices.create(
                                container.accountId, clientId, number, today, from, to, invoiceIds,
                                report.total, report.totalAmountCents, showAmounts, showNotes,
                            )
                        }
                        if (ok) {
                            container.showMessage("Invoice ${number.trim()} created")
                            onBack()
                        }
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { confirmCreate = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SummaryCard(report: TimeReport, from: LocalDate, to: LocalDate, currency: String) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${Fmt.date(from)} – ${Fmt.date(to)}", style = MaterialTheme.typography.titleMedium)
            Text(
                "${report.total.formatHm()}  (${report.total.formatDecimalHours()} h)",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            report.totalAmountCents?.let {
                Text(formatMoney(it, currency), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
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
