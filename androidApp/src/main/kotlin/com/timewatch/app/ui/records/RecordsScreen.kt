package com.timewatch.app.ui.records

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.EntryItem
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.LocalDateSaver
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.EditTarget
import com.timewatch.app.ui.components.EntryEditor
import com.timewatch.app.ui.components.EntryRow
import com.timewatch.app.ui.components.FilterMenuChip
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.app.ui.rememberNow
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.dailyTotals
import com.timewatch.shared.model.totalAmount
import com.timewatch.shared.model.totalWorked
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.time.Duration

enum class SortOrder(val label: String) {
    Newest("Newest first"),
    Oldest("Oldest first"),
    Longest("Longest first"),
    ByClient("By client"),
}

private class Section(val key: String, val title: String?, val total: Duration, val entries: List<TimeEntry>)

@Composable
fun RecordsScreen() {
    val vm = appViewModel { EntriesViewModel(it) }
    val catalogVm = appViewModel { CatalogViewModel(it) }
    val catalog by catalogVm.catalog.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val periods = remember(settings.firstDayOfWeek) { vm.periods }
    val now by rememberNow()
    val today = periods.dateOf(now)

    var mode by rememberSaveable { mutableStateOf(CalendarMode.Month) }
    var anchor by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(today) }
    var selStart by rememberSaveable { mutableStateOf<String?>(null) }
    var selEnd by rememberSaveable { mutableStateOf<String?>(null) }
    var clientFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var projectFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var taskFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(SortOrder.Newest) }
    var editing by remember { mutableStateOf<EditTarget?>(null) }

    val selection: ClosedRange<LocalDate>? = selStart?.let { s -> LocalDate.parse(s)..LocalDate.parse(selEnd ?: s) }

    // Visible calendar period, [from, toExclusive).
    val (visibleFrom, visibleTo) = when (mode) {
        CalendarMode.Week -> periods.weekStart(anchor).let { it to it.plus(1, DateTimeUnit.WEEK) }
        CalendarMode.Month -> periods.monthStart(anchor).let { it to it.plus(1, DateTimeUnit.MONTH) }
        CalendarMode.Year -> LocalDate(anchor.year, 1, 1) to LocalDate(anchor.year + 1, 1, 1)
    }
    val loadFrom = minOf(visibleFrom, selection?.start ?: visibleFrom)
    val loadTo = maxOf(visibleTo, selection?.endInclusive?.plus(1, DateTimeUnit.DAY) ?: visibleTo)
    val loadRange = remember(loadFrom, loadTo, periods) { periods.dates(loadFrom, loadTo) }
    val entries by remember(loadRange) { vm.observe(loadRange) }.collectAsStateWithLifecycle(emptyList())

    val filtered = remember(entries, clientFilter, projectFilter, taskFilter) {
        entries.filter {
            (clientFilter == null || it.work.clientId == clientFilter) &&
                (projectFilter == null || it.work.projectId == projectFilter) &&
                (taskFilter == null || it.work.taskId == taskFilter)
        }
    }
    val daily = remember(filtered, now, periods) { filtered.dailyTotals(periods, now) }

    val listFrom = selection?.start ?: visibleFrom
    val listToExclusive = selection?.endInclusive?.plus(1, DateTimeUnit.DAY) ?: visibleTo
    val listRange = periods.dates(listFrom, listToExclusive)
    val listed = filtered.filter { it.span(now).intersect(listRange) != null }
    val total = listed.totalWorked(listRange, now)
    val amount = listed.totalAmount(listRange, now)

    val sections: List<Section> = when (sort) {
        SortOrder.Newest, SortOrder.Oldest -> {
            val byDay = listed.groupBy { periods.dateOf(it.start) }
            val days = if (sort == SortOrder.Newest) byDay.keys.sortedDescending() else byDay.keys.sorted()
            days.map { d ->
                val list = byDay.getValue(d).sortedBy { it.start }.let { if (sort == SortOrder.Newest) it.reversed() else it }
                Section("d$d", Fmt.dayLong(d), daily[d] ?: Duration.ZERO, list)
            }
        }
        SortOrder.Longest -> listOf(Section("all", null, total, listed.sortedByDescending { it.workedWithin(listRange, now) }))
        SortOrder.ByClient -> listed.groupBy { it.work.clientId }
            .map { (clientId, list) ->
                Section(
                    "c$clientId",
                    catalog.client(clientId)?.name ?: "No client",
                    list.totalWorked(listRange, now),
                    list.sortedByDescending { it.start },
                )
            }
            .sortedBy { it.title?.lowercase() }
    }

    fun tap(d: LocalDate) {
        val s = selStart?.let(LocalDate::parse)
        val e = selEnd?.let(LocalDate::parse)
        when {
            s == null -> { selStart = d.toString(); selEnd = d.toString() }
            s == e && d == s -> { selStart = null; selEnd = null }
            s == e -> { selStart = minOf(s, d).toString(); selEnd = maxOf(s, d).toString() }
            else -> { selStart = d.toString(); selEnd = d.toString() }
        }
    }

    fun shift(forward: Boolean) {
        val n = if (forward) 1 else -1
        anchor = when (mode) {
            CalendarMode.Week -> anchor.plus(n, DateTimeUnit.WEEK)
            CalendarMode.Month -> anchor.plus(n, DateTimeUnit.MONTH)
            CalendarMode.Year -> anchor.plus(n, DateTimeUnit.YEAR)
        }
    }

    val days = CalendarDays(periods, today, daily, selection, ::tap)
    val title = when (mode) {
        CalendarMode.Week -> "${Fmt.dayShort(visibleFrom)} – ${Fmt.dayShort(visibleTo.minus(1, DateTimeUnit.DAY))}"
        CalendarMode.Month -> Fmt.monthYear(visibleFrom)
        CalendarMode.Year -> visibleFrom.year.toString()
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    CalendarMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = m == mode,
                            onClick = { mode = m },
                            shape = SegmentedButtonDefaults.itemShape(i, CalendarMode.entries.size, MaterialTheme.shapes.small),
                        ) { Text(m.label) }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { shift(false) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous")
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    TextButton(onClick = { anchor = today }) { Text("Today") }
                    IconButton(onClick = { shift(true) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next")
                    }
                }
            }
            item {
                when (mode) {
                    CalendarMode.Week -> WeekCalendar(visibleFrom, days)
                    CalendarMode.Month -> MonthCalendar(visibleFrom, days)
                    CalendarMode.Year -> YearCalendar(visibleFrom.year, days) { month ->
                        anchor = month
                        mode = CalendarMode.Month
                    }
                }
            }
            item {
                Text(
                    if (selection == null) "Tap a day to select it, then another day to select a range." else "Tap a day to start a new selection.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (selection != null) {
                        InputChip(
                            selected = true,
                            onClick = { selStart = null; selEnd = null },
                            label = { Text(rangeLabel(selection)) },
                            trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Clear selection") },
                        )
                    }
                    FilterMenuChip("Client", catalog.activeClients.map { PickerOption(it.id, it.name) }, clientFilter, {
                        clientFilter = it
                        if (it != null && catalog.project(projectFilter)?.clientId != it) projectFilter = null
                    })
                    FilterMenuChip("Project", catalog.projectsFor(clientFilter).map { PickerOption(it.id, it.name) }, projectFilter, { projectFilter = it })
                    FilterMenuChip("Task", catalog.activeTasks.map { PickerOption(it.id, it.name) }, taskFilter, { taskFilter = it })
                    FilterMenuChip(
                        "Sort",
                        SortOrder.entries.map { PickerOption(it.name, it.label) },
                        sort.name,
                        { name -> sort = SortOrder.entries.first { it.name == name } },
                        allLabel = null,
                    )
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${rangeLabel(listFrom..listToExclusive.minus(1, DateTimeUnit.DAY))} · ${listed.size} ${if (listed.size == 1) "entry" else "entries"}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        buildString {
                            append("${total.formatHm()} (${total.formatDecimalHours()} h)")
                            if (amount != null) append(" · ${formatMoney(amount, settings.currency)}")
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (listed.isEmpty()) {
                item {
                    Text(
                        "No entries here. Tap + to add one.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            sections.forEach { section ->
                if (section.title != null) {
                    item(key = "h-${section.key}") {
                        HorizontalDivider()
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 24.dp, top = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(section.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text(section.total.formatHm(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                items(section.entries, key = { "${section.key}-${it.id}" }) { entry ->
                    EntryRow(
                        EntryItem.of(entry, now),
                        periods.timeZone,
                        catalog,
                        settings.currency,
                        showDate = sort == SortOrder.Longest || sort == SortOrder.ByClient,
                        onClick = { editing = EditTarget.Existing(entry) },
                    )
                }
            }
        }
        FloatingActionButton(
            onClick = { editing = EditTarget.New },
            shape = MaterialTheme.shapes.small,
            containerColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Filled.Add, contentDescription = "Add entry") }
    }

    editing?.let {
        EntryEditor(
            it, vm, catalogVm, catalog, settings.currency, periods.timeZone,
            onClose = { editing = null },
            newWork = com.timewatch.shared.model.WorkSelection(clientFilter, projectFilter, taskFilter),
        )
    }
}

private fun rangeLabel(range: ClosedRange<LocalDate>): String =
    if (range.start == range.endInclusive) Fmt.dayShort(range.start)
    else "${Fmt.dayShort(range.start)} – ${Fmt.dayShort(range.endInclusive)}"
