package com.timewatch.app.ui.records

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.FilterAltOff
import com.timewatch.shared.time.TimeRange
import kotlinx.datetime.Instant
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.timewatch.app.ui.components.DateRangeDialog
import com.timewatch.app.ui.components.EditTarget
import kotlinx.coroutines.launch
import com.timewatch.app.ui.components.EntryEditor
import com.timewatch.app.ui.components.EntryRow
import com.timewatch.app.ui.components.FilterMenuChip
import com.timewatch.app.ui.components.MultiFilterChip
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.app.ui.rememberNow
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.Event
import kotlin.time.Duration

/** How the list is sorted; the direction is kept apart (see [SortChip]). */
enum class SortOrder(val label: String, val descendingFirst: Boolean) {
    Date("Date", true),
    Length("Length", true),
    Amount("Amount", true),
    ByClient("Client", false),
}

private class Section(val key: String, val title: String?, val total: Duration, val entries: List<TimeEntry>)

@Composable
fun RecordsScreen() {
    val vm = appViewModel { EntriesViewModel(it) }
    val catalogVm = appViewModel { CatalogViewModel(it) }
    val catalog by catalogVm.catalog.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val periods = remember(settings) { vm.periods }
    val now by rememberNow()
    val today = periods.dateOf(now)

    var mode by rememberSaveable { mutableStateOf(CalendarMode.Month) }
    var coloring by rememberSaveable { mutableStateOf(com.timewatch.app.ui.components.ChartColoring.Status) }
    var coloringMenu by remember { mutableStateOf(false) }
    var anchor by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(today) }
    var selStart by rememberSaveable { mutableStateOf<String?>(null) }
    var selEnd by rememberSaveable { mutableStateOf<String?>(null) }
    var clientFilter by rememberSaveable { mutableStateOf(listOf<String>()) }
    var projectFilter by rememberSaveable { mutableStateOf(listOf<String>()) }
    var taskFilter by rememberSaveable { mutableStateOf(listOf<String>()) }
    var statusFilter by rememberSaveable { mutableStateOf(listOf<String>()) }
    var sort by rememberSaveable { mutableStateOf(SortOrder.Date) }
    var descending by rememberSaveable { mutableStateOf(true) }
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var pickRange by remember { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    // The search icon beside Sort opens a search over notes, clients, projects and tasks.
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    /** A change to selected entries that include invoiced or paid ones: asks first. */
    var lockedAction by remember { mutableStateOf<LockedAction?>(null) }
    var bulkEditing by remember { mutableStateOf(false) }
    var confirmBulkDelete by remember { mutableStateOf(false) }
    val selecting = selectedIds.isNotEmpty()
    /** The last entry tapped while selecting: the other end of a range. */
    var rangeAnchor by remember { mutableStateOf<String?>(null) }
    fun toggleSelected(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
        rangeAnchor = id
    }
    BackHandler(enabled = selecting && com.timewatch.app.ui.LocalTabShown.current) { selectedIds = emptyList() }

    val selection: ClosedRange<LocalDate>? = selStart?.let { s -> LocalDate.parse(s)..LocalDate.parse(selEnd ?: s) }

    // Visible calendar period, [from, toExclusive).
    val (visibleFrom, visibleTo) = when (mode) {
        CalendarMode.Week -> periods.weekStart(anchor).let { it to it.plus(1, DateTimeUnit.WEEK) }
        CalendarMode.Month -> periods.monthStart(anchor).let { it to it.plus(1, DateTimeUnit.MONTH) }
        CalendarMode.Year -> LocalDate(anchor.year, 1, 1) to LocalDate(anchor.year + 1, 1, 1)
    }
    fun shifted(a: LocalDate, n: Int): LocalDate = when (mode) {
        CalendarMode.Week -> a.plus(n, DateTimeUnit.WEEK)
        CalendarMode.Month -> a.plus(n, DateTimeUnit.MONTH)
        CalendarMode.Year -> a.plus(n, DateTimeUnit.YEAR)
    }
    fun periodStart(a: LocalDate): LocalDate = when (mode) {
        CalendarMode.Week -> periods.weekStart(a)
        CalendarMode.Month -> periods.monthStart(a)
        CalendarMode.Year -> LocalDate(a.year, 1, 1)
    }
    // The periods either side are loaded too, so they are already filled in as they slide into view.
    val prevFrom = periodStart(shifted(anchor, -1))
    val nextTo = periodStart(shifted(anchor, 2))
    // Load from the start of the week so weekly overtime is counted correctly.
    val loadFrom = periods.weekStart(minOf(prevFrom, selection?.start ?: prevFrom))
    val loadTo = maxOf(nextTo, selection?.endInclusive?.plus(1, DateTimeUnit.DAY) ?: visibleTo)
    val loadRange = remember(loadFrom, loadTo, periods, showAll) { if (showAll) ALL_TIME else periods.dates(loadFrom, loadTo) }
    val entries by remember(loadRange) { vm.observe(loadRange) }.collectAsStateWithLifecycle(emptyList())
    val sheet = remember(entries, now, catalog, periods) { vm.timesheet(entries, now, catalog) }

    val matches: (TimeEntry) -> Boolean = { e ->
        (clientFilter.isEmpty() || e.work.clientId in clientFilter) &&
            (projectFilter.isEmpty() || e.work.projectId in projectFilter) &&
            (taskFilter.isEmpty() || e.work.taskId in taskFilter) &&
            (statusFilter.isEmpty() || e.billingStatus.name in statusFilter) &&
            (query.isBlank() || listOf(e.note, catalog.client(e.work.clientId)?.name, catalog.project(e.work.projectId)?.name, catalog.task(e.work.taskId)?.name)
                .any { it?.contains(query.trim(), ignoreCase = true) == true })
    }
    val dayTotals = remember(sheet, clientFilter, projectFilter, taskFilter, statusFilter, query) { sheet.dayTotals(matches) }
    val daily = remember(dayTotals) { dayTotals.mapValues { it.value.worked } }

    // "All" lists every matching entry; otherwise the selected days or the visible calendar period.
    val allDays = if (showAll) daily.keys.filter { daily.getValue(it) > Duration.ZERO } else emptyList()
    val listFrom = if (showAll) allDays.minOrNull() ?: visibleFrom else selection?.start ?: visibleFrom
    val listToExclusive = if (showAll) (allDays.maxOrNull() ?: visibleFrom).plus(1, DateTimeUnit.DAY)
        else selection?.endInclusive?.plus(1, DateTimeUnit.DAY) ?: visibleTo
    val listed = sheet.entries(listFrom, listToExclusive, matches)
    val total = sheet.worked(listFrom, listToExclusive, matches)
    val amount = sheet.amount(listFrom, listToExclusive, matches)
    fun workedInList(e: TimeEntry) = sheet.entryWorked(e.id, listFrom, listToExclusive)
    fun amountInList(e: TimeEntry) = sheet.entryAmount(e.id, listFrom, listToExclusive)

    val sections: List<Section> = when (sort) {
        SortOrder.Date -> {
            val byDay = listed.groupBy { periods.dateOf(it.start).coerceAtLeast(listFrom) }
            val days = if (descending) byDay.keys.sortedDescending() else byDay.keys.sorted()
            days.map { d ->
                val list = byDay.getValue(d).sortedBy { it.start }.let { if (descending) it.reversed() else it }
                Section("d$d", Fmt.dayLong(d), daily[d] ?: Duration.ZERO, list)
            }
        }
        SortOrder.Length -> listOf(Section("all", null, total, listed.sortedBy { workedInList(it) }.let { if (descending) it.reversed() else it }))
        SortOrder.Amount -> listOf(Section("all", null, total, listed.sortedBy { amountInList(it) ?: -1L }.let { if (descending) it.reversed() else it }))
        SortOrder.ByClient -> listed.groupBy { it.work.clientId }
            .map { (clientId, list) ->
                Section(
                    "c$clientId",
                    catalog.client(clientId)?.name ?: "No client",
                    list.fold(Duration.ZERO) { t, e -> t + workedInList(e) },
                    list.sortedByDescending { it.start },
                )
            }
            .sortedBy { it.title?.lowercase() }
            .let { if (descending) it.reversed() else it }
    }

    // What the scroll slider's popup says for each line, following the sort.
    val scrollLabels: Map<Any, String> = remember(sections, sort, descending) {
        buildMap {
            sections.forEach { s ->
                val day = s.key.removePrefix("d").takeIf { s.key.startsWith("d") }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                fun label(e: TimeEntry?): String? = when (sort) {
                    SortOrder.Date -> day?.let(Fmt::date)
                    SortOrder.Length -> e?.let { workedInList(it).formatHm() }
                    SortOrder.Amount -> e?.let { amountInList(it)?.let { c -> formatMoney(c, settings.currency) } ?: "No rate" }
                    SortOrder.ByClient -> s.title
                }
                label(null)?.let { put("h-${s.key}", it) }
                s.entries.forEach { e -> label(e)?.let { put("${s.key}-${e.id}", it) } }
            }
        }
    }

    fun select(from: LocalDate?, to: LocalDate?) {
        showAll = false
        selStart = from?.toString()
        selEnd = to?.toString()
    }

    // Tap a day to select it, another day to make a range; the next tap clears the selection.
    // Reads the saved selection itself, not this screen's last-drawn copy: a busy screen (year view, filters) can
    // take a moment to redraw, and a quick second tap must still see the first.
    fun tap(d: LocalDate) {
        val s = selStart?.let(LocalDate::parse)
        val e = (selEnd ?: selStart)?.let(LocalDate::parse)
        when {
            s == null -> select(d, d)
            s == e && d != s -> select(minOf(s, d), maxOf(s, d))
            else -> select(null, null)
        }
    }

    // The calendar is a pager: the neighbouring periods sit either side and slide in with the finger.
    // It always rests on CENTER; once a swipe settles elsewhere, the anchor moves and it recenters
    // (the page shown is the same, so nothing jumps).
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = CAL_CENTER) { CAL_PAGES }
    val pagerScope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(pager) {
        // Waits while a swipe or glide is under way: recentering then would cancel it and lose that swipe.
        androidx.compose.runtime.snapshotFlow { if (pager.isScrollInProgress) null else pager.settledPage }.collect { p ->
            if (p != null && p != CAL_CENTER) {
                // Move the anchor and recenter in one step (no suspending in between), so no frame ever shows the
                // new anchor on the old page, even if the next swipe has already started.
                anchor = shifted(anchor, p - CAL_CENTER)
                pager.requestScrollToPage(CAL_CENTER + (pager.currentPage - p), pager.currentPageOffsetFraction)
            }
        }
    }
    fun shift(forward: Boolean) {
        pagerScope.launch(com.timewatch.app.ui.components.NormalSpeed) { pager.animateScrollToPage(CAL_CENTER + if (forward) 1 else -1) }
    }

    // By client: colored by the visible period's clients, largest first.
    val clientDays = remember(sheet, clientFilter, projectFilter, taskFilter, statusFilter, coloring) {
        if (coloring.byClient) sheet.dayClientTotals(matches) else emptyMap()
    }
    val visibleClients = remember(clientDays, visibleFrom, visibleTo) {
        clientDays.filterKeys { it >= visibleFrom && it < visibleTo }.values
            .flatMap { it.entries }.groupBy({ it.key }, { it.value.worked })
            .mapValues { (_, l) -> l.fold(Duration.ZERO) { a, b -> a + b } }
            .filterValues { it > Duration.ZERO }
            .entries.sortedByDescending { it.value }.map { it.key }
    }
    val clientColors = remember(visibleClients) { com.timewatch.app.ui.components.ClientPalette.assign(visibleClients) }
    // Phone calendar events (read-only), for the days loaded. Reloads when the phone's calendar changes.
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var calendarAllowed by remember { mutableStateOf(com.timewatch.app.PhoneCalendar.allowed(appContext)) }
    var calendarVersion by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(calendarAllowed) {
        if (calendarAllowed) com.timewatch.app.PhoneCalendar.changes(appContext).collect { calendarVersion++ }
    }
    val phoneCalendars by androidx.compose.runtime.produceState(emptyList<com.timewatch.app.PhoneCalendarInfo>(), calendarAllowed, calendarVersion) {
        value = com.timewatch.app.PhoneCalendar.calendars(appContext)
    }
    val shownCalendarIds = phoneCalendars.map { it.id }.filter { it.toString() !in settings.hiddenCalendars }.toSet()
    val phoneEvents by androidx.compose.runtime.produceState(emptyList<com.timewatch.app.PhoneEvent>(), loadFrom, loadTo, shownCalendarIds, calendarVersion) {
        value = com.timewatch.app.PhoneCalendar.events(appContext, loadFrom, loadTo, periods.timeZone, shownCalendarIds)
    }
    // By day, all-day events first, then by start time.
    val eventsByDay = remember(phoneEvents, periods.timeZone) {
        val map = HashMap<LocalDate, MutableList<com.timewatch.app.PhoneEvent>>()
        phoneEvents.forEach { e -> e.days(periods.timeZone).forEach { d -> map.getOrPut(d) { mutableListOf() }.add(e) } }
        map.mapValues { (_, list) -> list.sortedWith(compareBy({ !it.allDay }, { it.begin })) }
    }
    // The selected days' events, listed in full above their entries.
    val selectedEvents = remember(phoneEvents, selection, periods.timeZone) {
        selection?.let { sel -> phoneEvents.filter { e -> e.days(periods.timeZone).any { it in sel } } }.orEmpty()
            .sortedWith(compareBy({ it.begin.toEpochMilliseconds() / 86_400_000 }, { !it.allDay }, { it.begin }))
    }
    val askCalendar = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        calendarAllowed = granted
        if (!granted) (appContext as com.timewatch.app.TimewatchApp).container.showMessage(
            "Calendar access is off. You can allow it in the phone's Settings › Apps › Timewatch › Permissions.",
        )
    }
    var calendarsMenu by remember { mutableStateOf(false) }
    // The selected days' events start open for one day and folded for a range.
    var eventsOpen by remember(selection) { mutableStateOf(selection == null || selection.start == selection.endInclusive) }
    // The first visit to the calendar opens the menu once, offering to show phone calendar events.
    LaunchedEffect(Unit) {
        val store = (appContext as com.timewatch.app.TimewatchApp).container.settings
        if (!store.settings.value.calendarOffered) {
            store.update { it.copy(calendarOffered = true) }
            if (!calendarAllowed) calendarsMenu = true
        }
    }
    val days = CalendarDays(periods, today, dayTotals, selection, settings.currency, ::tap, coloring, clientDays, clientColors, eventsByDay)
    // Follows the pager while it is dragged, so the title changes as the next period slides in. Read only by the
    // header line, so a swipe doesn't redraw the whole screen halfway through.
    fun titleOf(page: Int): String {
        val titleFrom = periodStart(shifted(anchor, page - CAL_CENTER))
        return when (mode) {
        CalendarMode.Week -> "${Fmt.dayShort(titleFrom)} – ${Fmt.dayShort(titleFrom.plus(6, DateTimeUnit.DAY))}"
        CalendarMode.Month -> Fmt.monthYear(titleFrom)
        CalendarMode.Year -> titleFrom.year.toString()
        }
    }

    // Options for the filters narrow down as clients / projects are picked.
    // Filter choices: only what occurs in the entries of the days shown (selected days, the visible period, or
    // All), narrowed by the filters to their left. Anything already picked stays so it can be unpicked.
    val inRange = remember(sheet, listFrom, listToExclusive) { sheet.entries(listFrom, listToExclusive) }
    val clientOptions = (inRange.mapNotNull { it.work.clientId } + clientFilter).distinct()
        .mapNotNull { id -> catalog.client(id)?.let { PickerOption(id, it.name) } }
        .sortedBy { it.label.lowercase() }
    val forProjects = inRange.filter { clientFilter.isEmpty() || it.work.clientId in clientFilter }
    val projectOptions = (forProjects.mapNotNull { it.work.projectId } + projectFilter).distinct()
        .mapNotNull { id -> catalog.project(id) }
        .map { p -> PickerOption(p.id, catalog.client(p.clientId)?.let { "${p.name} · ${it.name}" } ?: p.name) }
        .sortedBy { it.label.lowercase() }
    val forTasks = forProjects.filter { projectFilter.isEmpty() || it.work.projectId in projectFilter }
    val taskOptions = (forTasks.mapNotNull { it.work.taskId } + taskFilter).distinct()
        .mapNotNull { id -> catalog.task(id) }
        .map { t -> PickerOption(t.id, catalog.project(t.projectId)?.let { "${t.name} · ${it.name}" } ?: t.name) }
        .sortedBy { it.label.lowercase() }
    val statusOptions = BillingStatus.entries
        .filter { s -> s.name in statusFilter || forTasks.any { (taskFilter.isEmpty() || it.work.taskId in taskFilter) && it.billingStatus == s } }
        .map { PickerOption(it.name, it.label) }

    val listState = rememberLazyListState()
    // A blank space at the end, just tall enough that the date row and filters can always be scrolled to the top.
    // Without it a short list (a filter with few or no entries) snaps back to the top of the screen. It is sized for
    // the tallest the list has been, so the list keeps its place when the keyboard closes and the screen grows.
    val listedIds = listed.map { it.id }
    // Until the filler is measured for newly listed entries it is a full screen, so nothing snaps meanwhile.
    val listedKey = remember(listedIds) { Any() }
    val currentKey by rememberUpdatedState(listedKey)
    var measuredFor by remember { mutableStateOf<Any?>(null) }
    var fillerPx by remember { mutableIntStateOf(0) }
    var tallestViewport by remember { mutableIntStateOf(0) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo }.collect { info ->
            tallestViewport = maxOf(tallestViewport, info.viewportSize.height)
            val anchor = info.visibleItemsInfo.firstOrNull { it.index == DATE_ROW_INDEX }
            val filler = info.visibleItemsInfo.lastOrNull()?.takeIf { it.index == info.totalItemsCount - 1 }
            if (anchor != null) {
                fillerPx = if (filler == null) 0
                    else (tallestViewport - info.afterContentPadding - (filler.offset - anchor.offset)).coerceAtLeast(0)
            }
            measuredFor = currentKey
        }
    }
    val density = LocalDensity.current

    fun guard(title: String, action: (List<String>) -> Unit) {
        val chosen = entries.filter { it.id in selectedIds }
        val locked = chosen.count { it.billingStatus != BillingStatus.Unbilled }
        if (locked == 0) action(selectedIds)
        else lockedAction = LockedAction(title, selectedIds, chosen.filter { it.billingStatus == BillingStatus.Unbilled }.map { it.id }, locked, action)
    }

    // The Invoice button: the picked entries go to a new invoice (with a warning when some are invoiced already).
    var invoiceWarning by remember { mutableStateOf<Int?>(null) }
    val container = (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.timewatch.app.TimewatchApp).container
    fun sendToInvoice() {
        val chosen = entries.filter { it.id in selectedIds && it.end != null }
        if (chosen.isEmpty()) return
        val accounts = chosen.map { it.accountId }.distinct()
        if (accounts.size > 1) { container.showMessage("Pick entries from one company for an invoice"); return }
        if (accounts.single() != container.workingAccountId.value) container.setCompanyFilter(accounts.single())
        val days = chosen.map { periods.dateOf(it.start) }
        container.invoiceRequests.value = com.timewatch.app.InvoiceRequest(
            chosen.map { it.id }, chosen.map { it.work.clientId }.distinct().singleOrNull(), days.min(), days.max(),
        )
        selectedIds = emptyList()
    }
    fun invoiceSelected() {
        val invoiced = entries.count { it.id in selectedIds && it.billingStatus != BillingStatus.Unbilled }
        if (invoiced > 0) invoiceWarning = invoiced else sendToInvoice()
    }
    invoiceWarning?.let { n ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { invoiceWarning = null },
            title = { Text("Already invoiced") },
            text = { Text("$n of the selected ${if (n == 1) "entry is" else "entries are"} already on an invoice or paid. Putting ${if (n == 1) "it" else "them"} on a new invoice bills ${if (n == 1) "it" else "them"} twice.") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    androidx.compose.material3.TextButton(onClick = { invoiceWarning = null; sendToInvoice() }) { Text("Invoice all anyway") }
                    androidx.compose.material3.TextButton(onClick = {
                        invoiceWarning = null
                        selectedIds = entries.filter { it.id in selectedIds && it.billingStatus == BillingStatus.Unbilled }.map { it.id }
                        sendToInvoice()
                    }) { Text("Only those not invoiced") }
                    androidx.compose.material3.TextButton(onClick = { invoiceWarning = null }) { Text("Cancel") }
                }
            },
        )
    }

    Column(Modifier.fillMaxSize()) {
    if (selecting) {
        SelectionBar(
            count = selectedIds.size,
            onClose = { selectedIds = emptyList() },
            onSelectAll = { selectedIds = (selectedIds + listed.filter { it.end != null }.map { it.id }).distinct() },
            onEdit = { bulkEditing = true },
            onDelete = { confirmBulkDelete = true },
            onInvoice = { invoiceSelected() },
        )
        Text(
            "Tap the left side of an entry to pick it, the right side to pick everything from the last one you tapped.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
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
                    Box {
                        TextButton(onClick = { coloringMenu = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text(coloring.label, maxLines = 1)
                            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Color days by")
                        }
                        androidx.compose.material3.DropdownMenu(coloringMenu, onDismissRequest = { coloringMenu = false }) {
                            com.timewatch.app.ui.components.ChartColoring.entries.forEach { c ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(c.label, fontWeight = if (c == coloring) androidx.compose.ui.text.font.FontWeight.Bold else null) },
                                    onClick = { coloring = c; coloringMenu = false },
                                )
                            }
                        }
                    }
                    // Which phone calendars show their events (asks for calendar access the first time).
                    Box {
                        IconButton(onClick = { calendarsMenu = true }) {
                            Icon(
                                Icons.Filled.Event,
                                contentDescription = "Phone calendars",
                                tint = if (calendarAllowed && shownCalendarIds.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.DropdownMenu(calendarsMenu, onDismissRequest = { calendarsMenu = false }) {
                            when {
                                !calendarAllowed -> androidx.compose.material3.DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text("Show phone calendar events")
                                            Text(
                                                "Reads your phone's calendars to show events here. Nothing is saved or sent anywhere.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.width(240.dp),
                                            )
                                        }
                                    },
                                    onClick = { calendarsMenu = false; askCalendar.launch(android.Manifest.permission.READ_CALENDAR) },
                                )
                                phoneCalendars.isEmpty() -> androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("No calendars on this phone") }, enabled = false, onClick = {},
                                )
                                else -> phoneCalendars.forEach { cal ->
                                    val shown = cal.id in shownCalendarIds
                                    androidx.compose.material3.DropdownMenuItem(
                                        leadingIcon = { androidx.compose.material3.Checkbox(checked = shown, onCheckedChange = null) },
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(Modifier.size(12.dp).background(androidx.compose.ui.graphics.Color(cal.color)))
                                                Column(Modifier.padding(start = 8.dp)) {
                                                    Text(cal.name)
                                                    if (cal.account.isNotBlank() && cal.account != cal.name) {
                                                        Text(cal.account, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                }
                                            }
                                        },
                                        onClick = {
                                            val key = cal.id.toString()
                                            (appContext as com.timewatch.app.TimewatchApp).container.settings.update { s -> s.copy(hiddenCalendars = if (shown) s.hiddenCalendars + key else s.hiddenCalendars - key) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Text(titleOf(pager.currentPage), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    TextButton(onClick = { anchor = today }) { Text("Today") }
                    IconButton(onClick = { shift(true) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next")
                    }
                }
            }
            item {
                Column {
                // Follows the finger and slides to the next week / month / year.
                androidx.compose.foundation.pager.HorizontalPager(
                    pager,
                    beyondViewportPageCount = 1,
                    verticalAlignment = Alignment.Top,
                    // A flick moves on even if short; it glides into place from the finger's speed.
                    flingBehavior = com.timewatch.app.ui.components.rememberPeriodFling(pager, anchor to mode),
                ) { page ->
                val pageFrom = periodStart(shifted(anchor, page - CAL_CENTER))
                when (mode) {
                    CalendarMode.Week -> WeekCalendar(pageFrom, days)
                    CalendarMode.Month -> MonthCalendar(pageFrom, days)
                    CalendarMode.Year -> YearCalendar(pageFrom.year, days) { month ->
                        anchor = month
                        mode = CalendarMode.Month
                    }
                }
                }
                if (coloring.byClient && visibleClients.isNotEmpty()) {
                    com.timewatch.app.ui.components.ClientLegend(
                        clientColors.map { (id, color) -> (catalog.client(id)?.name ?: "No client") to color },
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                }
            }
            item {
                Text(
                    when {
                        selection == null -> "Tap a day to select it, then another day for a range."
                        selection.start == selection.endInclusive -> "Tap another day for a range, or the same day to clear."
                        else -> "Tap any day to clear the selection."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            // Row 1: date range (tap to pick it by hand) and sort.
            item {
                Column {
                com.timewatch.app.ui.components.ChipRow(contentPadding = 16.dp) {
                    FilterChip(
                        selected = selection != null || showAll,
                        onClick = { pickRange = true },
                        leadingIcon = { Icon(Icons.Filled.DateRange, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text(if (showAll && allDays.isEmpty()) "No entries" else rangeLabel(listFrom..listToExclusive.minus(1, DateTimeUnit.DAY)), maxLines = 1) },
                        trailingIcon = if (selection != null) ({
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Clear selection",
                                modifier = Modifier.size(18.dp).clickable { select(null, null) },
                            )
                        }) else null,
                    )
                    FilterChip(
                        selected = showAll,
                        onClick = { if (showAll) showAll = false else { select(null, null); showAll = true } },
                        label = { Text("All") },
                    )
                    com.timewatch.app.ui.components.SortChip(
                        SortOrder.entries.map { com.timewatch.app.ui.components.SortOption(it.name, it.label, it.descendingFirst) },
                        sort.name,
                        descending,
                        { o -> sort = SortOrder.valueOf(o.id); descending = o.descendingFirst },
                        { descending = !descending },
                    )
                    FilterChip(
                        selected = searching,
                        onClick = { searching = !searching; if (!searching) query = "" },
                        label = { Icon(Icons.Filled.Search, contentDescription = if (searching) "Close search" else "Search entries", modifier = Modifier.size(18.dp)) },
                    )
                }
                if (searching) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search notes, clients, projects, tasks") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = { IconButton(onClick = { query = ""; searching = false }) { Icon(Icons.Filled.Close, contentDescription = "Close search") } },
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                }
                }
            }
            // Row 2: filters (any number of each).
            item {
                com.timewatch.app.ui.components.ChipRow(contentPadding = 16.dp) {
                    com.timewatch.app.ui.components.CompanyFilterChip()
                    MultiFilterChip("Client", clientOptions, clientFilter) { picked ->
                        clientFilter = picked
                        val validProjects = catalog.activeProjects.filter { picked.isEmpty() || it.clientId in picked }.map { it.id }
                        projectFilter = projectFilter.filter { it in validProjects }
                    }
                    MultiFilterChip("Project", projectOptions, projectFilter) { projectFilter = it }
                    MultiFilterChip("Task", taskOptions, taskFilter) { taskFilter = it }
                    MultiFilterChip("Status", statusOptions, statusFilter, searchable = false) { statusFilter = it }
                    val filtered = clientFilter.isNotEmpty() || projectFilter.isNotEmpty() || taskFilter.isNotEmpty() || statusFilter.isNotEmpty()
                    IconButton(enabled = filtered, onClick = {
                        clientFilter = emptyList(); projectFilter = emptyList(); taskFilter = emptyList(); statusFilter = emptyList()
                    }) { Icon(Icons.Filled.Close, contentDescription = "Clear all filters") }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${listed.size} ${if (listed.size == 1) "entry" else "entries"}",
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
            // The selected days' phone calendar events, in full (the calendar only has room for short bars).
            // A single day shows them; a range starts with them folded away under their heading, since then it's
            // usually the entries that matter. Tapping the heading opens or folds them.
            if (selectedEvents.isNotEmpty()) {
                item(key = "events-h") {
                    Row(
                        Modifier.fillMaxWidth().clickable { eventsOpen = !eventsOpen }.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (eventsOpen) "Calendar" else "Calendar · ${selectedEvents.size} ${if (selectedEvents.size == 1) "event" else "events"}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // The same arrow as the Clients tree: right while folded, down while open.
                        Icon(
                            if (eventsOpen) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = if (eventsOpen) "Hide calendar events" else "Show calendar events",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp).size(16.dp),
                        )
                    }
                }
                val severalDays = selection != null && selection.start != selection.endInclusive
                if (eventsOpen) selectedEvents.forEach { ev ->
                    item(key = "ev-${ev.id}-${ev.begin.toEpochMilliseconds()}") {
                        PhoneEventRow(ev, phoneCalendars.firstOrNull { it.id == ev.calendarId }?.name, severalDays, periods.timeZone)
                    }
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
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(section.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text(section.total.formatHm(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                items(section.entries, key = { "${section.key}-${it.id}" }) { entry ->
                    EntryRow(
                        EntryItem.of(entry, sheet),
                        periods.timeZone,
                        catalog,
                        settings.currency,
                        showDate = sort == SortOrder.Length || sort == SortOrder.Amount || sort == SortOrder.ByClient,
                        // While selecting: the left half toggles this entry; the right half selects (or, on a
                        // selected entry, unselects) every entry from the last one tapped down to this one.
                        onClickSide = { right ->
                            if (!selecting) editing = EditTarget.Existing(entry)
                            else if (!right) toggleSelected(entry.id)
                            else {
                                val order = sections.flatMap { it.entries }.filter { it.end != null }.map { it.id }.distinct()
                                val a = order.indexOf(rangeAnchor)
                                val b = order.indexOf(entry.id)
                                if (a < 0 || b < 0) toggleSelected(entry.id)
                                else {
                                    val range = order.subList(minOf(a, b), maxOf(a, b) + 1).toSet()
                                    selectedIds = if (entry.id in selectedIds) selectedIds.filterNot { it in range } else (selectedIds + range).distinct()
                                    rangeAnchor = entry.id
                                }
                            }
                        },
                        onLongClick = { toggleSelected(entry.id) },
                        selected = entry.id in selectedIds,
                    )
                    HorizontalDivider(Modifier.padding(start = 5.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
            item(key = "filler") { Spacer(if (measuredFor !== listedKey) Modifier.fillParentMaxHeight() else Modifier.height(with(density) { fillerPx.toDp() })) }
        }
        com.timewatch.app.ui.components.FastScroller(listState, Modifier.align(Alignment.TopEnd)) { scrollLabels[it] }
        if (!selecting) com.timewatch.app.ui.components.AddFab("Add entry", Modifier.align(Alignment.BottomEnd).padding(16.dp), onClick = { editing = EditTarget.New })
    }
    }

    if (bulkEditing) {
        val chosen = entries.filter { it.id in selectedIds }
        val catalogs by catalogVm.catalogs.collectAsStateWithLifecycle()
        // Client, project and rate can only change when every chosen entry is from one company.
        val oneCompany = chosen.map { it.accountId }.distinct().singleOrNull()?.let(catalogs::get)
        BulkEditDialog(chosen, oneCompany, settings.currency, catalogVm, onApply = { edit, status ->
            bulkEditing = false
            guard("Change entries") { ids ->
                if (!edit.isEmpty) vm.bulkEdit(ids, edit) {}
                status?.let { vm.setBillingStatus(ids, it) }
            }
        }, onDismiss = { bulkEditing = false })
    }
    if (confirmBulkDelete) {
        ConfirmDeleteMany(selectedIds.size, onConfirm = {
            confirmBulkDelete = false
            guard("Delete entries") { ids -> vm.deleteAll(ids) { selectedIds = emptyList() } }
        }, onDismiss = { confirmBulkDelete = false })
    }

    lockedAction?.let { a ->
        LockedEntriesDialog(
            a.title, a.lockedCount, a.unlockedIds.size,
            onAll = { lockedAction = null; a.run(a.allIds) },
            onUninvoicedOnly = { lockedAction = null; a.run(a.unlockedIds) },
            onDismiss = { lockedAction = null },
        )
    }

    if (pickRange) {
        DateRangeDialog(
            initialFrom = listFrom,
            initialTo = listToExclusive.minus(1, DateTimeUnit.DAY),
            onPick = { from, to ->
                select(from, to)
                anchor = from
            },
            onDismiss = { pickRange = false },
        )
    }

    editing?.let {
        EntryEditor(
            it, vm, catalogVm, catalog, settings.currency, periods.timeZone,
            onClose = { editing = null },
            newWork = WorkSelection(clientFilter.singleOrNull(), projectFilter.singleOrNull(), taskFilter.singleOrNull()),
        )
    }
}

/** Index of the date-range row in the list (segmented buttons, title, calendar, hint, then it). */
private const val DATE_ROW_INDEX = 4

private val ALL_TIME = TimeRange(Instant.parse("1970-01-01T00:00:00Z"), Instant.parse("2200-01-01T00:00:00Z"))

private class LockedAction(val title: String, val allIds: List<String>, val unlockedIds: List<String>, val lockedCount: Int, val run: (List<String>) -> Unit)

private fun rangeLabel(range: ClosedRange<LocalDate>): String =
    if (range.start == range.endInclusive) Fmt.dayShort(range.start)
    else "${Fmt.monthDay(range.start)} – ${Fmt.monthDay(range.endInclusive)}"

private const val CAL_PAGES = 10_001
private const val CAL_CENTER = 5_000

/** A phone calendar event in the list: a bar in its color, its full name, when, which calendar and where. */
@Composable
private fun PhoneEventRow(event: com.timewatch.app.PhoneEvent, calendar: String?, showDate: Boolean, zone: kotlinx.datetime.TimeZone) {
    val start = event.begin.toLocalDateTime(if (event.allDay) kotlinx.datetime.TimeZone.UTC else zone)
    val whenText = buildString {
        if (showDate) append(Fmt.dayShort(start.date)).append("  ")
        if (event.allDay) append("All day")
        else append(Fmt.time(event.begin, zone)).append(" – ").append(Fmt.time(event.end, zone))
    }
    Row(
        Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(androidx.compose.ui.graphics.Color(event.color)))
        Column(Modifier.padding(start = 10.dp)) {
            Text(event.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(whenText, calendar, event.location).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
