package com.timewatch.app.ui.projects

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
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.Overtime
import com.timewatch.shared.model.Project
import com.timewatch.shared.model.Rate
import com.timewatch.shared.money.RateInput
import com.timewatch.shared.money.formatMoney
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
    var tab by rememberSaveable { mutableStateOf(CatalogTab.Clients) }
    var editing by remember { mutableStateOf<Editing?>(null) }
    val stats = rememberCatalogStats(settingsVm, catalog)

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp)) { com.timewatch.app.ui.components.CompanyFilterChip(allowAll = false) }
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            CatalogTab.entries.forEach { t ->
                Tab(selected = t == tab, onClick = { tab = t }, text = { Text(t.label) })
            }
        }
        when (tab) {
            CatalogTab.Clients -> ClientTree(catalog, currency, vm, stats) { editing = it }
            CatalogTab.Rates -> RateList(catalog, currency, vm) { editing = Editing.Rate(it) }
            CatalogTab.Mileage -> MileageList(catalog, currency, vm) { editing = Editing.Mileage(it) }
            CatalogTab.Tax -> TaxList(catalog, vm) { editing = Editing.Tax(it) }
        }
    }

    when (val e = editing) {
        is Editing.Client -> ClientDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Project -> ProjectDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Task -> TaskDialog(e.id, catalog, vm) { editing = null }
        is Editing.Rate -> RateDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Mileage -> MileageDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Tax -> TaxDialog(e.id, catalog, vm) { editing = null }
        null -> Unit
    }
}

// ---- Clients › projects › tasks

@Composable
private fun ClientTree(catalog: Catalog, currency: String, vm: CatalogViewModel, stats: CatalogStats, onEdit: (Editing) -> Unit) {
    // The arrow opens an item's projects or tasks; tapping its name opens its details. Each is separate.
    var expanded by rememberSaveable { mutableStateOf(listOf<String>()) }
    var details by rememberSaveable { mutableStateOf(listOf<String>()) }
    var adding by remember { mutableStateOf(false) }
    // Multi-select: a long press starts it; then taps add or remove rows. Keys are "Kind:id".
    var selectedKeys by rememberSaveable { mutableStateOf(listOf<String>()) }
    val sel = TreeSel(selectedKeys) { k -> selectedKeys = if (k in selectedKeys) selectedKeys - k else selectedKeys + k }
    androidx.activity.compose.BackHandler(enabled = sel.active && com.timewatch.app.ui.LocalTabShown.current) { selectedKeys = emptyList() }
    // Selected items that still exist (one may have been combined away meanwhile).
    val picked = selectedKeys.mapNotNull { k ->
        val (kind, id) = k.split(":", limit = 2).let { com.timewatch.shared.data.CatalogKind.valueOf(it[0]) to it[1] }
        val name = when (kind) {
            com.timewatch.shared.data.CatalogKind.Client -> catalog.client(id)?.takeIf { !it.deleted }?.name
            com.timewatch.shared.data.CatalogKind.Project -> catalog.project(id)?.takeIf { !it.deleted }?.name
            com.timewatch.shared.data.CatalogKind.Task -> catalog.task(id)?.takeIf { !it.deleted }?.name
        }
        name?.let { PickedItem(kind, id, it) }
    }
    fun toggle(id: String) {
        expanded = if (id in expanded) expanded - id else expanded + id
    }
    fun toggleDetails(id: String) {
        details = if (id in details) details - id else details + id
    }
    val activeClientIds = catalog.activeClients.map { it.id }.toSet()
    val orphanProjects = catalog.activeProjects.filter { it.clientId == null || it.clientId !in activeClientIds }
    val sharedTasks = catalog.activeTasks.filter { it.projectId == null }

    Column(Modifier.fillMaxSize()) {
    if (sel.active) CatalogSelectionBar(picked, catalog, vm, onClose = { selectedKeys = emptyList() })
    Box(Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        if (catalog.activeClients.isEmpty() && orphanProjects.isEmpty()) {
            item {
                Text(
                    "No clients yet. Tap + to add one. Tap a client's name for its details, the arrow for its projects.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        catalog.activeClients.forEach { client ->
            val projects = catalog.activeProjects.filter { it.clientId == client.id }
            val clientStats = stats.byClient[client.id] ?: ItemStats.EMPTY
            item(key = "c-${client.id}") {
                TreeRow(
                    level = 0,
                    title = client.name,
                    subtitle = "${count(projects.size, "project")}  ${count(clientStats.invoices, "invoice")}",
                    expanded = client.id in expanded,
                    onToggle = { toggle(client.id) },
                    onClick = sel.click(com.timewatch.shared.data.CatalogKind.Client, client.id) { toggleDetails(client.id) },
                    stats = clientStats,
                    currency = currency,
                    selected = sel.has(com.timewatch.shared.data.CatalogKind.Client, client.id),
                    archived = client.archived,
                    onLongClick = sel.longClick(com.timewatch.shared.data.CatalogKind.Client, client.id),
                )
            }
            if (client.id in details) {
                item(key = "s-${client.id}") {
                    ItemDetails(clientStats, currency, indent(1), clientInfo(client, catalog, currency), "Edit client") { onEdit(Editing.Client(client.id)) }
                }
            }
            if (client.id in expanded) {
                projectRows(projects, catalog, currency, vm, stats, expanded, details, ::toggle, ::toggleDetails, onEdit, sel)
                item(key = "add-p-${client.id}") {
                    AddRow(level = 1, placeholder = "New project for ${client.name}") { name ->
                        vm.addProject(name, client.id, client.defaultRateId) { id -> expanded = expanded + id }
                    }
                }
            }
        }
        if (orphanProjects.isNotEmpty()) {
            item(key = "c-$NO_CLIENT") {
                TreeRow(0, "No client", "Projects not tied to a client", NO_CLIENT in expanded, { toggle(NO_CLIENT) }, onClick = null)
            }
            if (NO_CLIENT in expanded) projectRows(orphanProjects, catalog, currency, vm, stats, expanded, details, ::toggle, ::toggleDetails, onEdit, sel)
        }
        if (sharedTasks.isNotEmpty()) {
            item(key = "c-$SHARED_TASKS") {
                TreeRow(0, "Tasks for all projects", "From before tasks belonged to a project", SHARED_TASKS in expanded, { toggle(SHARED_TASKS) }, onClick = null)
            }
            if (SHARED_TASKS in expanded) {
                items(sharedTasks, key = { "t-${it.id}" }) { task ->
                    taskRow(1, task, stats, currency, task.id in details, { toggleDetails(task.id) }, onEdit, sel)
                }
            }
        }
    }
        if (!sel.active) FloatingActionButton(
            onClick = { adding = true },
            shape = MaterialTheme.shapes.small,
            containerColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Filled.Add, contentDescription = "New client") }
    }
    }
    if (adding) {
        NewClientDialog(onDismiss = { adding = false }) { name ->
            adding = false
            vm.addClient(name) { id -> details = details + id }
        }
    }
}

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
        clientRate?.let { "Client rate" to rateDetail(it, currency) },
        catalog.rate(client.defaultRateId)?.let { "Default rate" to if (it.id == clientRate?.id) "Client rate" else it.label(currency) },
        c.notes.takeIf { it.isNotBlank() }?.let { "Notes" to it.trim() },
    )
}

private fun LazyListScope.projectRows(
    projects: List<Project>,
    catalog: Catalog,
    currency: String,
    vm: CatalogViewModel,
    stats: CatalogStats,
    expanded: List<String>,
    details: List<String>,
    toggle: (String) -> Unit,
    toggleDetails: (String) -> Unit,
    onEdit: (Editing) -> Unit,
    sel: TreeSel,
) {
    projects.forEach { project ->
        val tasks = catalog.activeTasks.filter { it.projectId == project.id }
        val projectStats = stats.byProject[project.id] ?: ItemStats.EMPTY
        item(key = "p-${project.id}") {
            TreeRow(
                level = 1,
                title = project.name,
                subtitle = "${count(tasks.size, "task")}  ${count(projectStats.invoices, "invoice")}",
                expanded = project.id in expanded,
                onToggle = { toggle(project.id) },
                onClick = sel.click(com.timewatch.shared.data.CatalogKind.Project, project.id) { toggleDetails(project.id) },
                stats = projectStats,
                currency = currency,
                selected = sel.has(com.timewatch.shared.data.CatalogKind.Project, project.id),
                archived = project.archived,
                onLongClick = sel.longClick(com.timewatch.shared.data.CatalogKind.Project, project.id),
            )
        }
        if (project.id in details) {
            item(key = "s-${project.id}") {
                val rate = catalog.rate(project.defaultRateId)
                ItemDetails(projectStats, currency, indent(2), listOfNotNull(rate?.let { "Default rate" to it.label(currency) }), "Edit project") {
                    onEdit(Editing.Project(project.id))
                }
            }
        }
        if (project.id in expanded) {
            items(tasks, key = { "t-${it.id}" }) { task -> taskRow(2, task, stats, currency, task.id in details, { toggleDetails(task.id) }, onEdit, sel) }
            item(key = "add-t-${project.id}") {
                AddRow(level = 2, placeholder = "New task for ${project.name}") { name -> vm.addTask(name, project.id) }
            }
        }
    }
}

private fun indent(level: Int): Dp = 16.dp + 24.dp * level

private fun count(n: Int, one: String) = "$n ${if (n == 1) one else one + "s"}"

/** A task line: name, its invoices, and its totals. Tapping it opens its details, with a pencil to edit it. */
@Composable
private fun taskRow(level: Int, task: com.timewatch.shared.model.Task, stats: CatalogStats, currency: String, open: Boolean, onToggleDetails: () -> Unit, onEdit: (Editing) -> Unit, sel: TreeSel) {
    val taskStats = stats.byTask[task.id] ?: ItemStats.EMPTY
    Column {
        TreeRow(
            level, task.name, count(taskStats.invoices, "invoice"), null, null, stats = taskStats, currency = currency,
            selected = sel.has(com.timewatch.shared.data.CatalogKind.Task, task.id),
            archived = task.archived,
            onLongClick = sel.longClick(com.timewatch.shared.data.CatalogKind.Task, task.id),
            onClick = sel.click(com.timewatch.shared.data.CatalogKind.Task, task.id, onToggleDetails),
        )
        if (open) ItemDetails(taskStats, currency, indent(level + 1), emptyList(), "Edit task") { onEdit(Editing.Task(task.id)) }
    }
}

/** One tree line: indented by [level], arrow on the right when it can open ([expanded] non-null). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TreeRow(
    level: Int,
    title: String,
    subtitle: String?,
    expanded: Boolean?,
    onToggle: (() -> Unit)?,
    stats: ItemStats? = null,
    currency: String = "",
    /** Picked in the multi-select (highlighted). */
    selected: Boolean = false,
    archived: Boolean = false,
    /** Long press: starts / changes the multi-select. */
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)?,
) {
    val tap = onClick ?: onToggle
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                .then(
                    if (tap != null || onLongClick != null) Modifier.combinedClickable(onClick = { tap?.invoke() }, onLongClick = onLongClick)
                    else Modifier,
                ),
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
                if (sub != null) {
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            if (stats != null) StatsColumns(stats, currency)
            if (expanded != null && onToggle != null) {
                IconButton(onClick = onToggle) {
                    Icon(
                        if (expanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = if (expanded) "Close" else "Open",
                    )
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
private fun RateList(catalog: Catalog, currency: String, vm: CatalogViewModel, onClick: (String) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(16.dp)) { RateAdd(currency) { vm.addRate(it) } }
            HorizontalDivider()
        }
        if (catalog.activeRates.isEmpty()) {
            item {
                Text(
                    "No rates yet. Add one, then set it as a default on clients or projects. Tap a rate to set up overtime.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(catalog.activeRates, key = { it.id }) { rate ->
            ListItem(
                headlineContent = {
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
                supportingContent = { Text(rateDetail(rate, currency)) },
                modifier = Modifier.clickable { onClick(rate.id) },
            )
            HorizontalDivider()
        }
    }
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

@Composable
private fun RateAdd(currency: String, onAdd: (RateInput) -> Unit) {
    var name by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    val cents = parseMoneyToCents(amount)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it }, placeholder = { Text("Rate name") }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedTextField(
            amount, { amount = it },
            placeholder = { Text("${currency}/h") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = amount.isNotBlank() && cents == null,
            modifier = Modifier.width(96.dp),
        )
        Button(
            onClick = {
                onAdd(RateInput(name.trim(), cents!!))
                name = ""
                amount = ""
            },
            enabled = cents != null,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.height(56.dp),
        ) { Text("Add") }
    }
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
                TextButton(onClick = onSave) { Text("Save") }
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
    val own = catalog.clientRate(id)
    var rateId by remember { mutableStateOf(client.defaultRateId?.takeIf { it != own?.id }) }
    var ownAmount by remember { mutableStateOf(own?.let { formatMoney(it.hourlyCents, "").replace(",", "") }.orEmpty()) }
    var ownDefault by remember { mutableStateOf(own != null && client.defaultRateId == own.id) }
    var overtimeOn by remember { mutableStateOf(own?.overtime?.isConfigured == true) }
    var daily by remember { mutableStateOf(own?.overtime?.dailyMinutes?.let(::hours) ?: if (own?.overtime?.isConfigured == true) "" else "8") }
    var weekly by remember { mutableStateOf(own?.overtime?.weeklyMinutes?.let(::hours) ?: if (own?.overtime?.isConfigured == true) "" else "40") }
    var percent by remember { mutableStateOf((own?.overtime?.percent ?: 150).toString()) }
    var applyToExisting by remember { mutableStateOf(false) }
    val ownCents = parseMoneyToCents(ownAmount)
    val ownValid = ownAmount.isBlank() || ownCents != null
    val dailyMinutes = parseHours(daily)
    val weeklyMinutes = parseHours(weekly)
    val percentValue = percent.trim().toIntOrNull()?.takeIf { it >= 100 }
    val overtimeValid = !overtimeOn || (dailyMinutes.isSuccess && weeklyMinutes.isSuccess && percentValue != null &&
        (dailyMinutes.getOrNull() != null || weeklyMinutes.getOrNull() != null))
    var address by remember { mutableStateOf(client.contact.address) }
    var phone by remember { mutableStateOf(client.contact.phone) }
    var email by remember { mutableStateOf(client.contact.email) }
    var notes by remember { mutableStateOf(client.contact.notes) }
    var archived by remember { mutableStateOf(client.archived) }
    EditDialog(
        title = "Edit client",
        onSave = {
            if (ownValid && (ownCents == null || overtimeValid)) {
                if (archived != client.archived) vm.setArchived(com.timewatch.shared.data.CatalogKind.Client, listOf(id), archived)
                val overtime = if (overtimeOn) Overtime(dailyMinutes.getOrNull(), weeklyMinutes.getOrNull(), percentValue!!) else Overtime.NONE
                val edit = com.timewatch.shared.data.ClientRateEdit(ownCents, overtime, ownDefault && ownCents != null, applyToExisting)
                vm.updateClient(
                    id, name, if (ownDefault && ownCents != null) null else rateId,
                    ContactInfo(address, com.timewatch.shared.model.formatPhone(phone), email, notes),
                    // Untouched when the client never had its own rate and none was typed.
                    edit.takeIf { own != null || ownCents != null }, onClose,
                )
            }
        },
        onDelete = { vm.deleteClient(id) },
        deleteWarning = "\"${client.name}\", its projects and their tasks will be removed from the lists. Existing time entries keep them.",
        onClose = onClose,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Client rate", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                ownAmount, { ownAmount = it },
                label = { Text("Per hour ($currency)") },
                placeholder = { Text("None") },
                singleLine = true,
                isError = !ownValid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Switch(checked = ownDefault && ownCents != null, onCheckedChange = { ownDefault = it }, enabled = ownCents != null)
                Text("Default", style = MaterialTheme.typography.labelMedium)
            }
        }
        if (ownCents != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Overtime", modifier = Modifier.weight(1f))
                Switch(checked = overtimeOn, onCheckedChange = { overtimeOn = it })
            }
            if (overtimeOn) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        daily, { daily = it }, label = { Text("After h/day") }, singleLine = true, isError = dailyMinutes.isFailure,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        weekly, { weekly = it }, label = { Text("After h/week") }, singleLine = true, isError = weeklyMinutes.isFailure,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    percent, { percent = it }, label = { Text("Overtime pay (% of rate)") }, singleLine = true, isError = percentValue == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
            }
            if (own != null) {
                Row(
                    Modifier.fillMaxWidth().toggleable(applyToExisting, role = Role.Checkbox, onValueChange = { applyToExisting = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = applyToExisting, onCheckedChange = null)
                    Text("Also apply changes to existing unpaid entries", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        Text(
            "E.g. your pay as an employee. Not on the rates list; offered only for this client. Default picks it automatically for this client's hours.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!(ownDefault && ownCents != null)) {
            PickerField(
                label = "Default rate",
                options = rateOptions(catalog, currency),
                selectedLabel = catalog.rate(rateId)?.label(currency),
                onSelect = { rateId = it },
            )
        }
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
    }
}

@Composable
private fun ProjectDialog(id: String, catalog: Catalog, currency: String, vm: CatalogViewModel, onClose: () -> Unit) {
    val project = catalog.project(id) ?: return onClose()
    var name by remember { mutableStateOf(project.name) }
    var clientId by remember { mutableStateOf(project.clientId) }
    var rateId by remember { mutableStateOf(project.defaultRateId) }
    var archived by remember { mutableStateOf(project.archived) }
    EditDialog(
        title = "Edit project",
        onSave = {
            if (archived != project.archived) vm.setArchived(com.timewatch.shared.data.CatalogKind.Project, listOf(id), archived)
            vm.updateProject(id, name, clientId, rateId, onClose)
        },
        onDelete = { vm.deleteProject(id) },
        deleteWarning = "\"${project.name}\" and its tasks will be removed from the lists. Existing time entries keep them.",
        onClose = onClose,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PickerField(
            label = "Client",
            options = catalog.activeClients.map { PickerOption(it.id, it.name) },
            selectedLabel = catalog.client(clientId)?.name,
            onSelect = { clientId = it },
            noneLabel = "No client",
        )
        PickerField(
            label = "Default rate",
            options = catalog.ratesFor(clientId).map { PickerOption(it.id, it.label(currency)) },
            selectedLabel = catalog.rate(rateId)?.label(currency),
            onSelect = { rateId = it },
            noneLabel = "Use client's rate",
        )
        ArchiveCheck(archived) { archived = it }
    }
}

@Composable
private fun TaskDialog(id: String, catalog: Catalog, vm: CatalogViewModel, onClose: () -> Unit) {
    val task = catalog.task(id) ?: return onClose()
    var name by remember { mutableStateOf(task.name) }
    var projectId by remember { mutableStateOf(task.projectId) }
    var archived by remember { mutableStateOf(task.archived) }
    EditDialog(
        title = "Edit task",
        onSave = {
            if (archived != task.archived) vm.setArchived(com.timewatch.shared.data.CatalogKind.Task, listOf(id), archived)
            vm.updateTask(id, name, projectId, onClose)
        },
        onDelete = { vm.deleteTask(id) },
        deleteWarning = "\"${task.name}\" will be removed from the lists. Existing time entries keep it.",
        onClose = onClose,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PickerField(
            label = "Project",
            options = catalog.activeProjects.map { p -> PickerOption(p.id, catalog.client(p.clientId)?.let { "${p.name} · ${it.name}" } ?: p.name) },
            selectedLabel = catalog.project(projectId)?.name,
            onSelect = { projectId = it },
            noneLabel = "All projects",
        )
        ArchiveCheck(archived) { archived = it }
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
    var applyToExisting by remember { mutableStateOf(false) }
    var unpaidCount by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(id) { unpaidCount = vm.unpaidEntriesWithRate(id) }
    val cents = parseMoneyToCents(amount)
    val dailyMinutes = parseHours(daily)
    val weeklyMinutes = parseHours(weekly)
    val percentValue = percent.trim().toIntOrNull()?.takeIf { it >= 100 }
    val overtimeValid = !overtimeOn || (dailyMinutes.isSuccess && weeklyMinutes.isSuccess && percentValue != null &&
        (dailyMinutes.getOrNull() != null || weeklyMinutes.getOrNull() != null))
    val overtime = if (overtimeOn && overtimeValid) Overtime(dailyMinutes.getOrNull(), weeklyMinutes.getOrNull(), percentValue!!) else Overtime.NONE

    EditDialog(
        title = "Edit rate",
        onSave = { if (cents != null && overtimeValid) vm.updateRate(id, RateInput(name, cents), overtime, applyToExisting, onClose) },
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

// ---- Mileage rates

@Composable
private fun MileageList(catalog: Catalog, currency: String, vm: CatalogViewModel, onClick: (String) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(16.dp)) { MileageAdd(currency) { vm.addMileageRate(it) } }
            HorizontalDivider()
        }
        if (catalog.activeMileageRates.isEmpty()) {
            item {
                Text(
                    "No mileage rates yet. Add one (for example IRS at 0.725 a mile), then pick it next to Miles on an entry.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(catalog.activeMileageRates, key = { it.id }) { rate ->
            ListItem(
                headlineContent = { Text(rate.name.ifBlank { "Unnamed rate" }) },
                supportingContent = { Text("${formatMills(rate.millsPerMile, currency)} per mile") },
                modifier = Modifier.clickable { onClick(rate.id) },
            )
            HorizontalDivider()
        }
    }
}

@Composable
private fun MileageAdd(currency: String, onAdd: (MileageInput) -> Unit) {
    var name by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    val mills = parseMoneyToMills(amount)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it }, placeholder = { Text("Rate name") }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedTextField(
            amount, { amount = it },
            placeholder = { Text("${currency}/mi") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = amount.isNotBlank() && mills == null,
            modifier = Modifier.width(96.dp),
        )
        Button(
            onClick = {
                onAdd(MileageInput(name.trim(), mills!!))
                name = ""
                amount = ""
            },
            enabled = mills != null,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.height(56.dp),
        ) { Text("Add") }
    }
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
private fun TaxList(catalog: Catalog, vm: CatalogViewModel, onClick: (String) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(16.dp)) { TaxAdd { vm.addTaxRate(it) } }
            HorizontalDivider()
        }
        if (catalog.activeTaxRates.isEmpty()) {
            item {
                Text(
                    "No tax rates yet. Add one (for example Sales tax at 6.25%), then pick it when making an invoice. " +
                        "It is charged on the line items you tick as taxable.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(catalog.activeTaxRates, key = { it.id }) { rate ->
            ListItem(
                headlineContent = { Text(rate.name.ifBlank { "Unnamed tax" }) },
                supportingContent = { Text(formatPercent(rate.percentThousandths)) },
                modifier = Modifier.clickable { onClick(rate.id) },
            )
            HorizontalDivider()
        }
    }
}

@Composable
private fun TaxAdd(onAdd: (TaxInput) -> Unit) {
    var name by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    val pct = parsePercentToThousandths(amount)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it }, placeholder = { Text("Tax name") }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedTextField(
            amount, { amount = it },
            placeholder = { Text("%") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = amount.isNotBlank() && pct == null,
            modifier = Modifier.width(96.dp),
        )
        Button(
            onClick = {
                onAdd(TaxInput(name.trim(), pct!!))
                name = ""
                amount = ""
            },
            enabled = pct != null,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.height(56.dp),
        ) { Text("Add") }
    }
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
