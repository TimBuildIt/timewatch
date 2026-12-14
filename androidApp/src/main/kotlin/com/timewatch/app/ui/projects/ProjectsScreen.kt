package com.timewatch.app.ui.projects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.PickerField
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.money.RateInput
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.money.parseMoneyToCents

private enum class CatalogTab(val label: String) { Clients("Clients"), Projects("Projects"), Tasks("Tasks"), Rates("Rates") }

/** What the edit dialog is open for. */
private sealed interface Editing {
    data class Client(val id: String) : Editing
    data class Project(val id: String) : Editing
    data class Task(val id: String) : Editing
    data class Rate(val id: String) : Editing
}

@Composable
fun ProjectsScreen() {
    val vm = appViewModel { CatalogViewModel(it) }
    val settingsVm = appViewModel { EntriesViewModel(it) }
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val settings by settingsVm.settings.collectAsStateWithLifecycle()
    val currency = settings.currency
    var tab by rememberSaveable { mutableStateOf(CatalogTab.Projects) }
    var editing by remember { mutableStateOf<Editing?>(null) }

    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            CatalogTab.entries.forEach { t ->
                Tab(selected = t == tab, onClick = { tab = t }, text = { Text(t.label) })
            }
        }
        when (tab) {
            CatalogTab.Clients -> CatalogList(
                addRow = { QuickAdd("New client") { name -> vm.addClient(name) } },
                items = catalog.activeClients.map { c ->
                    val projects = catalog.activeProjects.count { it.clientId == c.id }
                    Row3(c.id, c.name, listOfNotNull(
                        "$projects project${if (projects == 1) "" else "s"}",
                        catalog.rate(c.defaultRateId)?.let { "Default ${it.label(currency)}" },
                    ).joinToString(" · "))
                },
                empty = "No clients yet. Type a name above and tap Add.",
                onClick = { editing = Editing.Client(it) },
            )
            CatalogTab.Projects -> {
                var clientForNew by rememberSaveable { mutableStateOf<String?>(null) }
                CatalogList(
                    addRow = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PickerField(
                                label = "Client for new project",
                                options = catalog.activeClients.map { PickerOption(it.id, it.name) },
                                selectedLabel = catalog.client(clientForNew)?.name,
                                onSelect = { clientForNew = it },
                                onAdd = { name -> vm.addClient(name) { clientForNew = it } },
                            )
                            QuickAdd("New project") { name -> vm.addProject(name, clientForNew, catalog.client(clientForNew)?.defaultRateId) }
                        }
                    },
                    items = catalog.activeProjects
                        .sortedWith(compareBy({ catalog.client(it.clientId)?.name?.lowercase() ?: "~" }, { it.name.lowercase() }))
                        .map { p ->
                            Row3(p.id, p.name, listOfNotNull(
                                catalog.client(p.clientId)?.name ?: "No client",
                                catalog.rate(p.defaultRateId)?.label(currency),
                            ).joinToString(" · "))
                        },
                    empty = "No projects yet. Pick a client, type a project name and tap Add.",
                    onClick = { editing = Editing.Project(it) },
                )
            }
            CatalogTab.Tasks -> CatalogList(
                addRow = { QuickAdd("New task (e.g. Framing, Travel)") { name -> vm.addTask(name) } },
                items = catalog.activeTasks.map { Row3(it.id, it.name, null) },
                empty = "No tasks yet. Tasks are optional and can be used on any project.",
                onClick = { editing = Editing.Task(it) },
            )
            CatalogTab.Rates -> CatalogList(
                addRow = { RateAdd(currency) { vm.addRate(it) } },
                items = catalog.activeRates.map { Row3(it.id, it.name.ifBlank { "Unnamed rate" }, "${formatMoney(it.hourlyCents, currency)} per hour") },
                empty = "No rates yet. Add one, then set it as a default on clients or projects.",
                onClick = { editing = Editing.Rate(it) },
            )
        }
    }

    when (val e = editing) {
        is Editing.Client -> ClientDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Project -> ProjectDialog(e.id, catalog, currency, vm) { editing = null }
        is Editing.Task -> TaskDialog(e.id, catalog, vm) { editing = null }
        is Editing.Rate -> RateDialog(e.id, catalog, currency, vm) { editing = null }
        null -> Unit
    }
}

private data class Row3(val id: String, val title: String, val subtitle: String?)

@Composable
private fun CatalogList(addRow: @Composable () -> Unit, items: List<Row3>, empty: String, onClick: (String) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Column(Modifier.padding(16.dp)) { addRow() } }
        item { HorizontalDivider() }
        if (items.isEmpty()) {
            item { Text(empty, modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(items, key = { it.id }) { row ->
            ListItem(
                headlineContent = { Text(row.title) },
                supportingContent = row.subtitle?.let { { Text(it) } },
                modifier = Modifier.clickable { onClick(row.id) },
            )
            HorizontalDivider()
        }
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
            placeholder = { Text(placeholder) },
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
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() } },
        confirmButton = { TextButton(onClick = onSave) { Text("Save") } },
        dismissButton = {
            Row {
                TextButton(onClick = { confirm = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete?") },
            text = { Text(deleteWarning) },
            confirmButton = {
                TextButton(onClick = { confirm = false; onDelete(); onClose() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun rateOptions(catalog: Catalog, currency: String) = catalog.activeRates.map { PickerOption(it.id, it.label(currency)) }

@Composable
private fun ClientDialog(id: String, catalog: Catalog, currency: String, vm: CatalogViewModel, onClose: () -> Unit) {
    val client = catalog.client(id) ?: return onClose()
    var name by remember { mutableStateOf(client.name) }
    var rateId by remember { mutableStateOf(client.defaultRateId) }
    EditDialog(
        title = "Edit client",
        onSave = { vm.updateClient(id, name, rateId, onClose) },
        onDelete = { vm.deleteClient(id) },
        deleteWarning = "\"${client.name}\" and its projects will be removed from the lists. Existing time entries keep them.",
        onClose = onClose,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PickerField(
            label = "Default rate",
            options = rateOptions(catalog, currency),
            selectedLabel = catalog.rate(rateId)?.label(currency),
            onSelect = { rateId = it },
        )
    }
}

@Composable
private fun ProjectDialog(id: String, catalog: Catalog, currency: String, vm: CatalogViewModel, onClose: () -> Unit) {
    val project = catalog.project(id) ?: return onClose()
    var name by remember { mutableStateOf(project.name) }
    var clientId by remember { mutableStateOf(project.clientId) }
    var rateId by remember { mutableStateOf(project.defaultRateId) }
    EditDialog(
        title = "Edit project",
        onSave = { vm.updateProject(id, name, clientId, rateId, onClose) },
        onDelete = { vm.deleteProject(id) },
        deleteWarning = "\"${project.name}\" will be removed from the lists. Existing time entries keep it.",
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
            options = rateOptions(catalog, currency),
            selectedLabel = catalog.rate(rateId)?.label(currency),
            onSelect = { rateId = it },
            noneLabel = "Use client's rate",
        )
    }
}

@Composable
private fun TaskDialog(id: String, catalog: Catalog, vm: CatalogViewModel, onClose: () -> Unit) {
    val task = catalog.task(id) ?: return onClose()
    var name by remember { mutableStateOf(task.name) }
    EditDialog(
        title = "Edit task",
        onSave = { vm.updateTask(id, name, onClose) },
        onDelete = { vm.deleteTask(id) },
        deleteWarning = "\"${task.name}\" will be removed from the lists. Existing time entries keep it.",
        onClose = onClose,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun RateDialog(id: String, catalog: Catalog, currency: String, vm: CatalogViewModel, onClose: () -> Unit) {
    val rate = catalog.rate(id) ?: return onClose()
    var name by remember { mutableStateOf(rate.name) }
    var amount by remember { mutableStateOf(formatMoney(rate.hourlyCents, "").replace(",", "")) }
    val cents = parseMoneyToCents(amount)
    EditDialog(
        title = "Edit rate",
        onSave = { if (cents != null) vm.updateRate(id, RateInput(name, cents), onClose) },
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
        Text(
            "Changing the amount applies to new work. Past entries keep the rate they were recorded with.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
