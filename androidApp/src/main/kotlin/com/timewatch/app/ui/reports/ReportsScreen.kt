package com.timewatch.app.ui.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.TimewatchApp
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.LocalDateSaver
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.PickerField
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.app.ui.components.pickerMillisToDate
import com.timewatch.app.ui.components.toPickerMillis
import com.timewatch.app.ui.rememberNow
import com.timewatch.shared.report.ReportBuilder
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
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
    Custom("Custom…"),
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

@Composable
fun ReportsScreen() {
    val vm = appViewModel { EntriesViewModel(it) }
    val context = LocalContext.current
    val container = (context.applicationContext as TimewatchApp).container
    val catalogVm = appViewModel { CatalogViewModel(it) }
    val catalog by catalogVm.catalog.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val periods = remember(settings.firstDayOfWeek) { vm.periods }
    var clientId by rememberSaveable { mutableStateOf<String?>(null) }
    val now by rememberNow()
    val today = periods.dateOf(now)

    var period by rememberSaveable { mutableStateOf(ReportPeriod.ThisWeek) }
    var customFrom by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(periods.monthStart(today)) }
    var customTo by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(today) }
    var pickRange by remember { mutableStateOf(false) }

    val (from, to) = if (period == ReportPeriod.Custom) customFrom to customTo else period.dates(periods, today)
    val range = remember(from, to) { periods.dates(from, to.plus(1, DateTimeUnit.DAY)) }
    val entries by remember(range) { vm.observe(range) }.collectAsStateWithLifecycle(emptyList())
    val clientName = catalog.client(clientId)?.name
    val report = remember(entries, from, to, now, catalog, clientId) {
        val forClient = if (clientId == null) entries else entries.filter { it.work.clientId == clientId }
        ReportBuilder.build(forClient, from, to, periods, now, catalog, clientName)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Reports & invoices", style = MaterialTheme.typography.headlineSmall) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ReportPeriod.entries) { p ->
                    FilterChip(
                        selected = p == period,
                        onClick = {
                            period = p
                            if (p == ReportPeriod.Custom) pickRange = true
                        },
                        label = { Text(p.label) },
                    )
                }
            }
        }
        item {
            PickerField(
                label = "Client",
                options = catalog.activeClients.map { PickerOption(it.id, it.name) },
                selectedLabel = clientName,
                onSelect = { clientId = it },
                noneLabel = "All clients",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${Fmt.date(from)} – ${Fmt.date(to)}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${report.total.formatHm()}  (${report.total.formatDecimalHours()} h)",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    report.totalAmountCents?.let {
                        Text(formatMoney(it, settings.currency), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        "${plural(report.daysWorked, "day")} worked · ${plural(report.rows.size, "entry", "entries")}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { ReportExporter.sharePdf(context, report, settings.currency, container::showMessage) },
                    enabled = report.rows.isNotEmpty(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Export PDF")
                }
                OutlinedButton(
                    onClick = { ReportExporter.shareCsv(context, report, settings.currency, container::showMessage) },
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
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = customFrom.toPickerMillis(),
            initialSelectedEndDateMillis = customTo.toPickerMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { pickRange = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val start = state.selectedStartDateMillis?.pickerMillisToDate()
                        val end = state.selectedEndDateMillis?.pickerMillisToDate() ?: start
                        if (start != null && end != null) {
                            customFrom = start
                            customTo = end
                        }
                        pickRange = false
                    },
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickRange = false }) { Text("Cancel") } },
        ) {
            DateRangePicker(state = state, modifier = Modifier.weight(1f))
        }
    }
}

private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
