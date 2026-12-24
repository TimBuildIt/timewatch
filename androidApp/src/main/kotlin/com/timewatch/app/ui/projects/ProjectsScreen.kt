package com.timewatch.app.ui.projects

import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import androidx.compose.ui.text.style.TextOverflow
import com.timewatch.shared.model.formatMills
import com.timewatch.shared.money.MileageInput
import com.timewatch.shared.model.TaxInput
import com.timewatch.shared.model.ContactInfo
import com.timewatch.shared.model.formatPercent
import com.timewatch.shared.model.parsePercentToThousandths
import com.timewatch.app.ui.components.ConfirmDeleteDialog
import com.timewatch.app.ui.components.DialogButtonRow
import com.timewatch.shared.money.parseMoneyToMills
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.PickerField
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.app.ui.components.FilterMenuChip
import com.timewatch.app.ui.components.ListToolsPanel
import com.timewatch.app.ui.components.pullToReveal
import com.timewatch.app.ui.components.rememberListSelection
import com.timewatch.app.ui.components.rememberListTools
import com.timewatch.app.ui.components.sideClickable
import androidx.compose.foundation.layout.size
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.Overtime
import com.timewatch.shared.model.Project
import com.timewatch.shared.model.Rate
import com.timewatch.shared.money.RateInput
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.time.formatHoursMinutes
import com.timewatch.shared.money.parseMoneyToCents

private enum class CatalogTab(val label: String) { Clients("Clients"), Rates("Rates"), Mileage("Mileage"), Tax("Tax") }

/** What the edit dialog is open for. */
private sealed interface Editing {
    data class Client(val id: String) : Editing
    data class Project(val id: String) : Editing
    data class Task(val id: String) : Editing
    data class Rate(val id: String) : Editing
    data class Mileage(val id: String) : Editing
    data class Tax(val id: String) : Editing
}

private const val NO_CLIENT = "no-client"
private const val SHARED_TASKS = "shared-tasks"

@Composable
fun ProjectsScreen() {
    val vm = appViewModel { CatalogViewModel(it) }
    val settingsVm = appViewModel { EntriesViewModel(it) }
    val catalog by vm.working.collectAsStateWithLifecycle()
    val settings by settingsVm.settings.collectAsStateWithLifecycle()
    val currency = settings.currency
    // Swiping sideways cycles through the tabs, like tapping them.
    val pager = androidx.compose.foundation.pager.rememberPagerState { CatalogTab.entries.size }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val tab = CatalogTab.entries[pager.currentPage]
    var editing by remember { mutableStateOf<Editing?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp)) { com.timewatch.app.ui.components.CompanyFilterChip(allowAll = false) }
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            CatalogTab.entries.forEach { t ->
                Tab(selected = t == tab, onClick = { scope.launch { pager.animateScrollToPage(t.ordinal) } }, text = { Text(t.label) })
            }
        }
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 0, key = { it }) { page ->
        when (CatalogTab.entries[page]) {
            CatalogTab.Clients -> ClientTree(catalog, currency, vm, settingsVm) { editing = it }
            CatalogTab.Rates -> RateList(catalog, currency, vm) { editing = it }
            CatalogTab.Mileage -> MileageList(catalog, currency, vm) { editing = it }
            CatalogTab.Tax -> TaxList(catalog, vm) { editing = it }
        }
        }
    }

    when (val e = editing) {
        is Editing.Client -> ClientDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Project -> ProjectDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Task -> TaskDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Rate -> RateDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Mileage -> MileageDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Tax -> TaxDialog(e.id, catalog, vm) { editing = null }
        null -> Unit
    }
}

// ---- Clients › projects › tasks

/** How the client tree is ordered (clients, and the projects and tasks inside each). */
private enum class TreeSort(val label: String, val descendingFirst: Boolean) { Name("Name", false), Hours("Hours", true), Billed("Billed", true), Unpaid("Unpaid", true) }


/** One line of the flattened tree. [key] is "Kind:id" for selectable lines. */
private sealed interface TreeLine {
    val key: String
    data class ClientLine(val client: com.timewatch.shared.model.Client, val projects: Int, val open: Boolean) : TreeLine { override val key get() = "Client:${client.id}" }
    data class ProjectLine(val project: Project, val level: Int, val tasks: Int, val open: Boolean) : TreeLine { override val key get() = "Project:${project.id}" }
    data class TaskLine(val task: com.timewatch.shared.model.Task, val level: Int) : TreeLine { override val key get() = "Task:${task.id}" }
    data class GroupLine(val id: String, val title: String, val subtitle: String, val open: Boolean) : TreeLine { override val key get() = "Group:$id" }
    data class Details(val owner: String) : TreeLine { override val key get() = "Details:$owner" }
    data class AddLine(val parent: String, val level: Int, val placeholder: String) : TreeLine { override val key get() = "Add:$parent" }
}

@Composable
private fun ClientTree(catalog: Catalog, currency: String, vm: CatalogViewModel, settingsVm: EntriesViewModel, onEdit: (Editing) -> Unit) {
    // Tapping the left side of a line opens its details; the right side (with the arrow) its projects or tasks.
    var expanded by rememberSaveable { mutableStateOf(listOf<String>()) }
    var details by rememberSaveable { mutableStateOf(listOf<String>()) }
    var adding by remember { mutableStateOf(false) }
    val tools = rememberListTools("clients")
    var sort by rememberSaveable { mutableStateOf(TreeSort.Name) }
    var descending by rememberSaveable { mutableStateOf(false) }
    // Two checkboxes: which items show. Normal only, to start with.
    var showActive by rememberSaveable { mutableStateOf(true) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    // The totals on each line: all time, or this year (plus anything still unpaid from before).
    var yearToDate by rememberSaveable { mutableStateOf(true) }
    val stats = rememberCatalogStats(settingsVm, catalog, yearToDate)
    val sel = rememberListSelection("clients")
    androidx.activity.compose.BackHandler(enabled = sel.active && com.timewatch.app.ui.LocalTabShown.current) { sel.clear() }
    fun toggle(id: String) { expanded = if (id in expanded) expanded - id else expanded + id }
    fun toggleDetails(id: String) { details = if (id in details) details - id else details + id }

    // ---- Which lines are shown, in order.
    val searching = tools.query.isNotBlank()
    fun keep(archived: Boolean) = if (archived) showArchived else showActive
    fun <T> sorted(items: List<T>, name: (T) -> String, st: (T) -> ItemStats): List<T> = when (sort) {
        TreeSort.Name -> items.sortedBy { name(it).lowercase() }
        TreeSort.Hours -> items.sortedBy { st(it).worked }
        TreeSort.Billed -> items.sortedBy { st(it).amountCents }
        TreeSort.Unpaid -> items.sortedBy { st(it).unpaidCents }
    }.let { if (descending) it.reversed() else it }
    val tasksOf = catalog.activeTasks.groupBy { it.projectId }
    val projectsOf = catalog.activeProjects.groupBy { it.clientId }
    fun taskHit(t: com.timewatch.shared.model.Task) = tools.matches(t.name)
    fun projectHit(p: Project) = tools.matches(p.name) || tasksOf[p.id].orEmpty().any(::taskHit)
    fun clientHit(c: com.timewatch.shared.model.Client) = tools.matches(c.name) || projectsOf[c.id].orEmpty().any(::projectHit)

    val lines = buildList {
        fun addTasks(tasks: List<com.timewatch.shared.model.Task>, level: Int, showAll: Boolean) {
            sorted(tasks.filter { keep(it.archived) && (showAll || taskHit(it)) }, { it.name }) { stats.byTask[it.id] ?: ItemStats.EMPTY }.forEach { t ->
                add(TreeLine.TaskLine(t, level))
                if (t.id in details) add(TreeLine.Details(t.id))
            }
        }
        fun addProjects(projects: List<Project>, showAll: Boolean, clientName: String?) {
            sorted(projects.filter { keep(it.archived) && (showAll || projectHit(it)) }, { it.name }) { stats.byProject[it.id] ?: ItemStats.EMPTY }.forEach { p ->
                val tasks = tasksOf[p.id].orEmpty()
                val showTasks = showAll || tools.matches(p.name)
                val open = p.id in expanded || (searching && !showTasks && tasks.any(::taskHit))
                add(TreeLine.ProjectLine(p, 1, tasks.size, open))
                if (p.id in details) add(TreeLine.Details(p.id))
                if (open) {
                    addTasks(tasks, 2, showTasks)
                    if (!searching) add(TreeLine.AddLine(p.id, 2, "New task for ${p.name}"))
                }
            }
            if (clientName != null) Unit
        }
        val active = catalog.activeClients.filter { keep(it.archived) && (!searching || clientHit(it)) }
        sorted(active, { it.name }) { stats.byClient[it.id] ?: ItemStats.EMPTY }.forEach { c ->
            val projects = projectsOf[c.id].orEmpty()
            val showAll = !searching || tools.matches(c.name)
            val open = c.id in expanded || (searching && !showAll)
            add(TreeLine.ClientLine(c, projects.size, open))
            if (c.id in details) add(TreeLine.Details(c.id))
            if (open) {
                addProjects(projects, showAll, c.name)
                if (!searching) add(TreeLine.AddLine(c.id, 1, "New project for ${c.name}"))
            }
        }
        val activeClientIds = catalog.activeClients.map { it.id }.toSet()
        val orphans = catalog.activeProjects.filter { it.clientId == null || it.clientId !in activeClientIds }
        if (orphans.any { keep(it.archived) && (!searching || projectHit(it)) }) {
            val open = NO_CLIENT in expanded || searching
            add(TreeLine.GroupLine(NO_CLIENT, "No client", "Projects not tied to a client", open))
            if (open) addProjects(orphans, !searching, null)
        }
        val shared = catalog.activeTasks.filter { it.projectId == null }
        if (shared.any { keep(it.archived) && (!searching || taskHit(it)) }) {
            val open = SHARED_TASKS in expanded || searching
            add(TreeLine.GroupLine(SHARED_TASKS, "Tasks for all projects", "From before tasks belonged to a project", open))
            if (open) addTasks(shared, 1, !searching)
        }
    }
    // What the scroll slider's popup says: the client for Name, else the line's own figure.
    val scrollLabels: Map<Any, String> = run {
        var client = ""
        lines.mapNotNull { line ->
            val st = when (line) {
                is TreeLine.ClientLine -> { client = line.client.name; stats.byClient[line.client.id] }
                is TreeLine.GroupLine -> { client = line.title; null }
                is TreeLine.ProjectLine -> stats.byProject[line.project.id]
                is TreeLine.TaskLine -> stats.byTask[line.task.id]
                else -> null
            } ?: ItemStats.EMPTY
            val text = when (sort) {
                TreeSort.Name -> client
                TreeSort.Hours -> st.worked.formatHoursMinutes()
                TreeSort.Billed -> formatMoney(st.amountCents, currency)
                TreeSort.Unpaid -> formatMoney(st.unpaidCents, currency)
            }
            text.takeIf { it.isNotEmpty() }?.let { line.key to it }
        }.toMap()
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val order = lines.filter { it is TreeLine.ClientLine || it is TreeLine.ProjectLine || it is TreeLine.TaskLine }.map { it.key }
    // Selected items that still exist (one may have been combined away meanwhile).
    val picked = sel.ids.mapNotNull { k ->
        val (kind, id) = k.split(":", limit = 2).let { com.timewatch.shared.data.CatalogKind.valueOf(it[0]) to it[1] }
        val name = when (kind) {
            com.timewatch.shared.data.CatalogKind.Client -> catalog.client(id)?.takeIf { !it.deleted }?.name
            com.timewatch.shared.data.CatalogKind.Project -> catalog.project(id)?.takeIf { !it.deleted }?.name
            com.timewatch.shared.data.CatalogKind.Task -> catalog.task(id)?.takeIf { !it.deleted }?.name
        }
        name?.let { PickedItem(kind, id, it) }
    }
    val filtered = sort != TreeSort.Name || descending || !showActive || showArchived
    if (filtered || searching) tools.shown = true

    /** Left: details (or pick it while selecting); right: open its children (or pick a range). */
    fun tapOf(key: String, onLeft: () -> Unit, onRight: () -> Unit): (Boolean) -> Unit = { right ->
        if (sel.active) sel.tap(key, right, order) else if (right) onRight() else onLeft()
    }

    Column(Modifier.fillMaxSize()) {
    if (sel.active) CatalogSelectionBar(picked, catalog, vm, onClose = { sel.clear() }, onSelectAll = { sel.addAll(order) })
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.pullToReveal(tools), state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
        if (tools.shown) item(key = "tools") {
            ListToolsPanel(tools, "Search clients, projects and tasks", filtered, onClear = { sort = TreeSort.Name; descending = false; showActive = true; showArchived = false }) {
                com.timewatch.app.ui.components.SortChip(
                    TreeSort.entries.map { com.timewatch.app.ui.components.SortOption(it.name, it.label, it.descendingFirst) },
                    sort.name,
                    descending,
                    { o -> sort = TreeSort.valueOf(o.id); descending = o.descendingFirst },
                    { descending = !descending },
                )
                StatusChip(showActive, showArchived, onActive = { showActive = it }, onArchived = { showArchived = it })
                // Just switches; it isn't a filter, so it never lights up.
                androidx.compose.material3.FilterChip(
                    selected = false,
                    onClick = { yearToDate = !yearToDate },
                    label = { Text(if (yearToDate) "Totals: YTD" else "Totals: Lifetime", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Filled.SwapHoriz, contentDescription = null, Modifier.size(18.dp)) },
                )
            }
        }
        if (lines.isEmpty()) {
            item {
                Text(
                    if (searching || filtered) "Nothing matches." else "No clients yet. Tap + to add one. Tap the left side of a client for its details, the right side for its projects.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(lines, key = { it.key }) { line ->
            when (line) {
                is TreeLine.ClientLine -> {
                    val c = line.client
                    val st = stats.byClient[c.id] ?: ItemStats.EMPTY
                    TreeRow(
                        0, c.name, "${count(line.projects, "project")}  ${count(st.invoices, "invoice")}", line.open, st, currency, detailsOpen = c.id in details,
                        selected = sel.has(line.key), archived = c.archived,
                        onLongClick = { sel.longPress(line.key) },
                        onTap = tapOf(line.key, { toggleDetails(c.id) }, { toggle(c.id) }),
                    )
                }
                is TreeLine.ProjectLine -> {
                    val p = line.project
                    val st = stats.byProject[p.id] ?: ItemStats.EMPTY
                    TreeRow(
                        line.level, p.name, "${count(line.tasks, "task")}  ${count(st.invoices, "invoice")}", line.open, st, currency, detailsOpen = p.id in details,
                        selected = sel.has(line.key), archived = p.archived,
                        onLongClick = { sel.longPress(line.key) },
                        onTap = tapOf(line.key, { toggleDetails(p.id) }, { toggle(p.id) }),
                    )
                }
                is TreeLine.TaskLine -> {
                    val t = line.task
                    val st = stats.byTask[t.id] ?: ItemStats.EMPTY
                    TreeRow(
                        line.level, t.name, count(st.invoices, "invoice"), null, st, currency, detailsOpen = t.id in details,
                        selected = sel.has(line.key), archived = t.archived,
                        onLongClick = { sel.longPress(line.key) },
                        onTap = tapOf(line.key, { toggleDetails(t.id) }, { toggleDetails(t.id) }),
                    )
                }
                is TreeLine.GroupLine -> TreeRow(0, line.title, line.subtitle, line.open, null, currency, onTap = { if (!sel.active) toggle(line.id) })
                is TreeLine.Details -> {
                    val id = line.owner
                    catalog.client(id)?.let { c ->
                        ItemDetails(stats.byClient[id] ?: ItemStats.EMPTY, currency, indent(1), clientInfo(c, catalog, currency), "Edit client") { onEdit(Editing.Client(id)) }
                    } ?: catalog.project(id)?.let { p ->
                        ItemDetails(stats.byProject[id] ?: ItemStats.EMPTY, currency, indent(2), rateInfo(catalog.rate(p.defaultRateId), p.rateMode, currency), "Edit project") {
                            onEdit(Editing.Project(id))
                        }
                    } ?: catalog.task(id)?.let { t ->
                        ItemDetails(stats.byTask[id] ?: ItemStats.EMPTY, currency, indent(3), rateInfo(catalog.rate(t.defaultRateId), t.rateMode, currency), "Edit task") {
                            onEdit(Editing.Task(id))
                        }
                    }
                }
                is TreeLine.AddLine -> AddRow(line.level, line.placeholder) { name ->
                    if (line.level == 1) vm.addProject(name, line.parent) { id -> expanded = expanded + id } else vm.addTask(name, line.parent)
                }
            }
        }
    }
        com.timewatch.app.ui.components.FastScroller(listState, Modifier.align(Alignment.TopEnd)) { scrollLabels[it] }
        if (!sel.active) com.timewatch.app.ui.components.AddFab("New client", Modifier.align(Alignment.BottomEnd).padding(16.dp), onClick = { adding = true })
    }
    }
    if (adding) {
        NewClientDialog(onDismiss = { adding = false }) { name ->
            adding = false
            vm.addClient(name) { id -> details = details + id }
        }
    }
}

private fun rateInfo(rate: Rate?, mode: com.timewatch.shared.model.RateMode, currency: String): List<Pair<String, String>> =
    listOfNotNull(rate?.let { "Default rate" to (if (mode == com.timewatch.shared.model.RateMode.Own) rateDetail(it, currency) else it.label(currency)) })

/** Asks for a new client's name; the rest is filled in with the pencil afterwards. */
@Composable
private fun NewClientDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New client") },
        text = {
            OutlinedTextField(
                name, { name = it },
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onAdd(name.trim()) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onAdd(name.trim()) }, enabled = name.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Everything known about a client, for its details panel. Blank fields are left out. */
private fun clientInfo(client: com.timewatch.shared.model.Client, catalog: Catalog, currency: String): List<Pair<String, String>> {
    val c = client.contact
    val clientRate = catalog.clientRate(client.id)
    return listOfNotNull(
        c.address.takeIf { it.isNotBlank() }?.let { "Address" to it.trim() },
        c.phone.takeIf { it.isNotBlank() }?.let { "Phone" to com.timewatch.shared.model.formatPhone(it) },
        c.email.takeIf { it.isNotBlank() }?.let { "Email" to it.trim() },
        catalog.rate(client.defaultRateId)?.let { "Default rate" to if (it.id == clientRate?.id) rateDetail(it, currency) else it.label(currency) },
        c.notes.takeIf { it.isNotBlank() }?.let { "Notes" to it.trim() },
    )
}

private fun indent(level: Int): Dp = 16.dp + 24.dp * level

private fun count(n: Int, one: String) = "$n ${if (n == 1) one else one + "s"}"

/**
 * One tree line, indented by [level]. Under the name: its counts and, when it can open ([expanded] non-null),
 * a small arrow. The left side of the line opens the details; the right side opens what is under it.
 */
@Composable
private fun TreeRow(
    level: Int,
    title: String,
    subtitle: String?,
    expanded: Boolean?,
    stats: ItemStats?,
    currency: String,
    /** Whether the row's details (the left side's tap) are showing: the small arrow under the name follows this. */
    detailsOpen: Boolean? = expanded,
    /** Picked in the multi-select (highlighted). */
    selected: Boolean = false,
    archived: Boolean = false,
    /** Long press: starts / changes the multi-select. */
    onLongClick: (() -> Unit)? = null,
    onTap: (right: Boolean) -> Unit,
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                .sideClickable(onLongClick, onTap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(indent(level) - 8.dp))
            if (level > 0) {
                Box(Modifier.width(3.dp).height(32.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = if (level == 1) 0.7f else 0.35f)))
            }
            Column(Modifier.weight(1f).padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
                Text(
                    title,
                    style = if (level == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                    fontWeight = if (level == 0) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (archived) MaterialTheme.colorScheme.onSurfaceVariant else androidx.compose.ui.graphics.Color.Unspecified,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(if (archived) "Archived" else null, subtitle).joinToString("  ").ifEmpty { null }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (sub != null) Text(
                        sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (detailsOpen != null) {
                        // As tall as the text beside it; points down while the details are showing.
                        com.timewatch.app.ui.components.ExpandArrow(
                            detailsOpen,
                            Modifier.padding(start = 4.dp).size(16.dp),
                            contentDescription = if (detailsOpen) "Details shown" else "Details hidden",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            if (stats != null) StatsColumns(stats, currency)
            if (expanded != null) {
                // The big arrow at the end, as before; the right side of the line opens it.
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    com.timewatch.app.ui.components.ExpandArrow(expanded, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Spacer(Modifier.width(if (stats != null) 12.dp else 48.dp))
            }
        }
        HorizontalDivider(Modifier.padding(start = indent(level)), color = MaterialTheme.colorScheme.surfaceVariant)
    }
}

@Composable
private fun AddRow(level: Int, placeholder: String, onAdd: (String) -> Unit) {
    Box(Modifier.padding(start = indent(level), end = 16.dp, top = 6.dp, bottom = 6.dp)) {
        QuickAdd(placeholder, onAdd)
    }
}

/** A text field + Add button for typing a new line item. */
@Composable
private fun QuickAdd(placeholder: String, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val submit = {
        if (text.isNotBlank()) {
            onAdd(text.trim())
            text = ""
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(placeholder, maxLines = 1) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.weight(1f),
        )
        Button(onClick = submit, enabled = text.isNotBlank(), shape = MaterialTheme.shapes.small, modifier = Modifier.height(56.dp)) {
            Text("Add")
        }
    }
}

// ---- Rates

@Composable
private fun RateList(catalog: Catalog, currency: String, vm: CatalogViewModel, onEdit: (Editing) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    SimpleCatalogList(
        key = "rates",
        all = catalog.activeRates,
        id = { it.id }, name = { it.name }, amount = { it.hourlyCents },
        supporting = { rateDetail(it, currency) },
        headline = { rate ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(rate.name.ifBlank { "Unnamed rate" })
                if (rate.overtime.isConfigured) {
                    Text(
                        "+OT",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiary,
                        modifier = Modifier.padding(start = 8.dp).background(MaterialTheme.colorScheme.tertiary).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        },
        emptyText = "No rates yet. Tap + to add one, then pick it as the default rate on clients, projects or tasks. Tap a rate to set up overtime.",
        searchHint = "Search rates",
        addLabel = "New rate",
        onAdd = { adding = true },
        onOpen = { onEdit(Editing.Rate(it.id)) },
        onDelete = { ids -> ids.forEach(vm::deleteRate) },
    )
    if (adding) NewAmountDialog("New rate", "Rate name", "Per hour ($currency)", ::parseMoneyToCents, onDismiss = { adding = false }) { n, v -> adding = false; vm.addRate(RateInput(n, v)) }
}

private fun hours(minutes: Int): String = if (minutes % 60 == 0) "${minutes / 60}" else "%.2f".format(minutes / 60.0).trimEnd('0')

private fun rateDetail(rate: Rate, currency: String): String = buildString {
    append("${formatMoney(rate.hourlyCents, currency)} per hour")
    val o = rate.overtime
    if (o.isConfigured) {
        val after = listOfNotNull(o.dailyMinutes?.let { "${hours(it)} h/day" }, o.weeklyMinutes?.let { "${hours(it)} h/week" })
        append(" · overtime after ${after.joinToString(" or ")} at ${o.percent}%")
    }
}

/** "8", "8.5" or "8:30" hours → minutes. Blank → null (off). */
private fun parseHours(text: String): Result<Int?> {
    val t = text.trim()
    if (t.isEmpty()) return Result.success(null)
    val minutes = if (':' in t) {
        val (h, m) = t.split(':', limit = 2)
        val hh = h.toIntOrNull()
        val mm = m.toIntOrNull()
        if (hh == null || mm == null || mm !in 0..59) null else hh * 60 + mm
    } else {
        t.replace(',', '.').toDoubleOrNull()?.let { (it * 60).toInt() }
    }
    return if (minutes == null || minutes < 0) Result.failure(IllegalArgumentException()) else Result.success(minutes)
}

// ---- Edit dialogs

/** "Archived": kept everywhere, but not offered on the Home screen. */
@Composable
private fun ArchiveCheck(archived: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(archived, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = archived, onCheckedChange = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text("Archived")
            Text("Not offered on the Home screen. Entries, totals and reports keep it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EditDialog(
    title: String,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    deleteWarning: String,
    onClose: () -> Unit,
    /** False while something typed can't be saved; Save is greyed out instead of doing nothing. */
    canSave: Boolean = true,
    content: @Composable () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() } },
        confirmButton = {
            DialogButtonRow(onDelete = { confirm = true }) {
                TextButton(onClick = onClose) { Text("Cancel") }
                // Save always closes the dialog; the change is written in the background.
                TextButton(enabled = canSave, onClick = { onSave(); onClose() }) { Text("Save") }
            }
        },
    )
    if (confirm) {
        ConfirmDeleteDialog("Delete?", deleteWarning, onConfirm = { confirm = false; onDelete(); onClose() }, onDismiss = { confirm = false })
    }
}

private fun rateOptions(catalog: Catalog, currency: String) = catalog.activeRates.map { PickerOption(it.id, it.label(currency)) }

@Composable
private fun ClientDialog(id: String, catalog: Catalog, currency: String, vm: CatalogViewModel, onClose: () -> Unit) {
    val client = catalog.client(id) ?: return onClose()
    var name by remember { mutableStateOf(client.name) }
    val rate = rememberItemRateForm("c-$id", client.rateMode, client.listRateId, catalog.clientRate(id))
    var address by remember { mutableStateOf(client.contact.address) }
    var phone by remember { mutableStateOf(client.contact.phone) }
    var email by remember { mutableStateOf(client.contact.email) }
    var notes by remember { mutableStateOf(client.contact.notes) }
    var archived by remember { mutableStateOf(client.archived) }
    EditDialog(
        title = "Edit client",
        onSave = {
            if (rate.valid) {
                if (archived != client.archived) vm.setArchived(com.timewatch.shared.data.CatalogKind.Client, listOf(id), archived)
                vm.saveClient(id, name, ContactInfo(address, com.timewatch.shared.model.formatPhone(phone), email, notes), rate.edit(), rate.applyTo, onClose)
            }
        },
        onDelete = { vm.deleteClient(id) },
        deleteWarning = "\"${client.name}\", its projects and their tasks will be removed from the lists. Existing time entries keep them.",
        onClose = onClose,
        canSave = rate.valid && name.isNotBlank(),
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        rate.Content(catalog.activeRates, currency, fallback = null)
        OutlinedTextField(address, { address = it }, label = { Text("Address") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            phone, { phone = it }, label = { Text("Phone") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            email, { email = it }, label = { Text("Email") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        Text("Address, phone and email appear on this client's invoices. Notes are only for you.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ArchiveCheck(archived) { archived = it }
        ApplyRatePicker(rate.applyTo, recursive = true) { rate.applyTo = it }
    }
}

@Composable
private fun ProjectDialog(id: String, catalog: Catalog, currency: String, vm: CatalogViewModel, onClose: () -> Unit) {
    val project = catalog.project(id) ?: return onClose()
    var name by remember { mutableStateOf(project.name) }
    var clientId by remember { mutableStateOf(project.clientId) }
    var archived by remember { mutableStateOf(project.archived) }
    val rate = rememberItemRateForm("p-$id", project.rateMode, project.listRateId, catalog.projectRate(id))
    EditDialog(
        title = "Edit project",
        onSave = {
            if (rate.valid) {
                if (archived != project.archived) vm.setArchived(com.timewatch.shared.data.CatalogKind.Project, listOf(id), archived)
                vm.saveProject(id, name, clientId, rate.edit(), rate.applyTo, onClose)
            }
        },
        onDelete = { vm.deleteProject(id) },
        deleteWarning = "\"${project.name}\" and its tasks will be removed from the lists. Existing time entries keep them.",
        onClose = onClose,
        canSave = rate.valid && name.isNotBlank(),
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PickerField(
            label = "Client",
            options = catalog.activeClients.map { PickerOption(it.id, it.name) },
            selectedLabel = catalog.client(clientId)?.name,
            onSelect = { clientId = it },
            noneLabel = "No client",
        )
        rate.Content(
            listOfNotNull(catalog.clientRate(clientId)) + catalog.activeRates, currency,
            fallback = catalog.rate(catalog.client(clientId)?.defaultRateId)?.let { "the client's rate (${it.label(currency)})" } ?: "the rate picked when working",
        )
        ArchiveCheck(archived) { archived = it }
        ApplyRatePicker(rate.applyTo, recursive = true) { rate.applyTo = it }
    }
}

@Composable
private fun TaskDialog(id: String, catalog: Catalog, currency: String, vm: CatalogViewModel, onClose: () -> Unit) {
    val task = catalog.task(id) ?: return onClose()
    var name by remember { mutableStateOf(task.name) }
    var projectId by remember { mutableStateOf(task.projectId) }
    var archived by remember { mutableStateOf(task.archived) }
    val rate = rememberItemRateForm("t-$id", task.rateMode, task.listRateId, catalog.taskRate(id))
    val project = catalog.project(projectId)
    EditDialog(
        title = "Edit task",
        onSave = {
            if (rate.valid) {
                if (archived != task.archived) vm.setArchived(com.timewatch.shared.data.CatalogKind.Task, listOf(id), archived)
                vm.saveTask(id, name, projectId, rate.edit(), rate.applyTo, onClose)
            }
        },
        onDelete = { vm.deleteTask(id) },
        deleteWarning = "\"${task.name}\" will be removed from the lists. Existing time entries keep it.",
        onClose = onClose,
        canSave = rate.valid && name.isNotBlank(),
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PickerField(
            label = "Project",
            options = catalog.activeProjects.map { p -> PickerOption(p.id, catalog.client(p.clientId)?.let { "${p.name} · ${it.name}" } ?: p.name) },
            selectedLabel = project?.name,
            onSelect = { projectId = it },
            noneLabel = "All projects",
        )
        val inherited = catalog.rate(catalog.defaultRateFor(project?.clientId, projectId, null))
        rate.Content(
            listOfNotNull(catalog.projectRate(projectId), catalog.clientRate(project?.clientId)) + catalog.activeRates, currency,
            fallback = inherited?.let { "the project's or client's rate (${it.label(currency)})" } ?: "the rate picked when working",
        )
        ArchiveCheck(archived) { archived = it }
        ApplyRatePicker(rate.applyTo, recursive = false) { rate.applyTo = it }
    }
}

@Composable
private fun RateDialog(id: String, catalog: Catalog, currency: String, vm: CatalogViewModel, onClose: () -> Unit) {
    val rate = catalog.rate(id) ?: return onClose()
    var name by remember { mutableStateOf(rate.name) }
    var amount by remember { mutableStateOf(formatMoney(rate.hourlyCents, "").replace(",", "")) }
    var overtimeOn by remember { mutableStateOf(rate.overtime.isConfigured) }
    var daily by remember { mutableStateOf(rate.overtime.dailyMinutes?.let(::hours) ?: if (rate.overtime.isConfigured) "" else "8") }
    var weekly by remember { mutableStateOf(rate.overtime.weeklyMinutes?.let(::hours) ?: if (rate.overtime.isConfigured) "" else "40") }
    var percent by remember { mutableStateOf(rate.overtime.percent.toString()) }
    var applyTo by remember { mutableStateOf<com.timewatch.shared.data.ApplyRateTo?>(null) }
    val cents = parseMoneyToCents(amount)
    val dailyMinutes = parseHours(daily)
    val weeklyMinutes = parseHours(weekly)
    val percentValue = percent.trim().toIntOrNull()?.takeIf { it >= 100 }
    val overtimeValid = !overtimeOn || (dailyMinutes.isSuccess && weeklyMinutes.isSuccess && percentValue != null &&
        (dailyMinutes.getOrNull() != null || weeklyMinutes.getOrNull() != null))
    val overtime = if (overtimeOn && overtimeValid) Overtime(dailyMinutes.getOrNull(), weeklyMinutes.getOrNull(), percentValue!!) else Overtime.NONE

    EditDialog(
        title = "Edit rate",
        onSave = { if (cents != null && overtimeValid) vm.updateRate(id, RateInput(name, cents), overtime, applyTo, onClose) },
        canSave = cents != null && overtimeValid,
        onDelete = { vm.deleteRate(id) },
        deleteWarning = "This rate will be removed from the lists. Existing time entries keep the amount they were recorded with.",
        onClose = onClose,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            amount, { amount = it },
            label = { Text("Amount per hour ($currency)") },
            singleLine = true,
            isError = cents == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Overtime", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Switch(checked = overtimeOn, onCheckedChange = { overtimeOn = it })
        }
        if (overtimeOn) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    daily, { daily = it },
                    label = { Text("After h/day") },
                    singleLine = true,
                    isError = dailyMinutes.isFailure,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    weekly, { weekly = it },
                    label = { Text("After h/week") },
                    singleLine = true,
                    isError = weeklyMinutes.isFailure,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                percent, { percent = it },
                label = { Text("Overtime pay (% of rate)") },
                singleLine = true,
                isError = percentValue == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Counts time on this rate. Leave a box empty to skip that limit. 150% is time and a half.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "Changes apply to new work. Past entries keep the amount and overtime they were recorded with.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ApplyRatePicker(applyTo, recursive = false) { applyTo = it }
    }
}

// ---- Mileage rates

@Composable
private fun MileageList(catalog: Catalog, currency: String, vm: CatalogViewModel, onEdit: (Editing) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    SimpleCatalogList(
        key = "mileage",
        all = catalog.activeMileageRates,
        id = { it.id }, name = { it.name }, amount = { it.millsPerMile },
        supporting = { "${formatMills(it.millsPerMile, currency)} per mile" },
        headline = { Text(it.name.ifBlank { "Unnamed rate" }) },
        emptyText = "No mileage rates yet. Tap + to add one (for example IRS at 0.725 a mile), then pick it next to Miles on an entry.",
        searchHint = "Search mileage rates",
        addLabel = "New mileage rate",
        onAdd = { adding = true },
        onOpen = { onEdit(Editing.Mileage(it.id)) },
        onDelete = { ids -> ids.forEach(vm::deleteMileageRate) },
    )
    if (adding) NewAmountDialog("New mileage rate", "Rate name", "Per mile ($currency)", ::parseMoneyToMills, onDismiss = { adding = false }) { n, v -> adding = false; vm.addMileageRate(MileageInput(n, v)) }
}

@Composable
private fun MileageDialog(id: String, catalog: Catalog, currency: String, vm: CatalogViewModel, onClose: () -> Unit) {
    val rate = catalog.mileageRate(id) ?: return onClose()
    var name by remember { mutableStateOf(rate.name) }
    var amount by remember { mutableStateOf(formatMills(rate.millsPerMile, "").replace(",", "")) }
    var applyToExisting by remember { mutableStateOf(false) }
    var unpaidCount by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(id) { unpaidCount = vm.unpaidEntriesWithMileageRate(id) }
    val mills = parseMoneyToMills(amount)

    EditDialog(
        title = "Edit mileage rate",
        onSave = { if (mills != null) vm.updateMileageRate(id, MileageInput(name, mills), applyToExisting, onClose) },
        canSave = mills != null,
        onDelete = { vm.deleteMileageRate(id) },
        deleteWarning = "This mileage rate will be removed from the lists. Existing entries keep the amount they were recorded with.",
        onClose = onClose,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            amount, { amount = it },
            label = { Text("Amount per mile ($currency)") },
            singleLine = true,
            isError = mills == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Changes apply to new entries. Past entries keep the rate they were recorded with.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.fillMaxWidth().toggleable(applyToExisting, role = Role.Checkbox, onValueChange = { applyToExisting = it }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = applyToExisting, onCheckedChange = null)
            Column(Modifier.padding(start = 8.dp)) {
                Text("Also apply to existing entries")
                Text(
                    unpaidCount?.let { "$it unpaid ${if (it == 1L) "entry uses" else "entries use"} this rate. " }.orEmpty() +
                        "Paid entries never change.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---- Tax rates

@Composable
private fun TaxList(catalog: Catalog, vm: CatalogViewModel, onEdit: (Editing) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    SimpleCatalogList(
        key = "tax",
        all = catalog.activeTaxRates,
        id = { it.id }, name = { it.name }, amount = { it.percentThousandths },
        supporting = { formatPercent(it.percentThousandths) },
        headline = { Text(it.name.ifBlank { "Unnamed tax" }) },
        emptyText = "No tax rates yet. Tap + to add one (for example Sales tax at 6.25%), then pick it when making an invoice. It is charged on the line items you tick as taxable.",
        searchHint = "Search tax rates",
        addLabel = "New tax rate",
        onAdd = { adding = true },
        onOpen = { onEdit(Editing.Tax(it.id)) },
        onDelete = { ids -> ids.forEach(vm::deleteTaxRate) },
    )
    if (adding) NewAmountDialog("New tax rate", "Tax name", "Percent (%)", ::parsePercentToThousandths, onDismiss = { adding = false }) { n, v -> adding = false; vm.addTaxRate(TaxInput(n, v)) }
}

@Composable
private fun TaxDialog(id: String, catalog: Catalog, vm: CatalogViewModel, onClose: () -> Unit) {
    val rate = catalog.taxRate(id) ?: return onClose()
    var name by remember { mutableStateOf(rate.name) }
    var amount by remember { mutableStateOf(formatPercent(rate.percentThousandths).removeSuffix("%")) }
    val pct = parsePercentToThousandths(amount)

    EditDialog(
        title = "Edit tax rate",
        onSave = { if (pct != null) vm.updateTaxRate(id, TaxInput(name, pct), onClose) },
        canSave = pct != null,
        onDelete = { vm.deleteTaxRate(id) },
        deleteWarning = "This tax rate will be removed from the lists. Invoices already made keep their tax.",
        onClose = onClose,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            amount, { amount = it },
            label = { Text("Percent") },
            suffix = { Text("%") },
            singleLine = true,
            isError = pct == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Changes apply to new invoices. Invoices already made keep the tax they were made with.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Name and amount for a new rate, mileage rate or tax: the same "+" then dialog as new clients. */
@Composable
private fun <T : Any> NewAmountDialog(
    title: String,
    nameLabel: String,
    amountLabel: String,
    parse: (String) -> T?,
    onDismiss: () -> Unit,
    onAdd: (String, T) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    val value = parse(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(nameLabel) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    amount, { amount = it },
                    label = { Text(amountLabel) },
                    singleLine = true,
                    isError = amount.isNotBlank() && value == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (value != null) onAdd(name.trim(), value) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(name.trim(), value!!) }, enabled = value != null) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Status: a menu with two checkboxes, Normal (on to start with) and Archived. Lit up when changed. */
@Composable
private fun StatusChip(active: Boolean, archived: Boolean, onActive: (Boolean) -> Unit, onArchived: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = when {
        active && archived -> "Status: All"
        active -> "Status"
        archived -> "Status: Archived"
        else -> "Status: None"
    }
    Box {
        androidx.compose.material3.FilterChip(
            selected = !active || archived,
            onClick = { open = true },
            label = { Text(label, maxLines = 1) },
        )
        androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
            listOf("Normal" to active, "Archived" to archived).forEachIndexed { i, (text, checked) ->
                androidx.compose.material3.DropdownMenuItem(
                    leadingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
                    text = { Text(text) },
                    onClick = { if (i == 0) onActive(!checked) else onArchived(!checked) },
                )
            }
        }
    }
}
