package com.timewatch.app.ui.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.components.PickerField
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.shared.data.CatalogKind
import com.timewatch.shared.model.Catalog

data class PickedItem(val kind: CatalogKind, val id: String, val name: String)

private fun plural(kind: CatalogKind, n: Int) = kind.label.lowercase() + if (n == 1) "" else "s"

/** What the pencil menu opened. */
private sealed interface SelectionAction {
    data object Combine : SelectionAction
    data class Convert(val to: CatalogKind) : SelectionAction
    data object Delete : SelectionAction
}

/**
 * Shown while rows are selected: count, and a pencil with archive / combine / convert / delete.
 * Combining and converting need rows of one type.
 */
@Composable
fun CatalogSelectionBar(picked: List<PickedItem>, catalog: Catalog, vm: CatalogViewModel, onClose: () -> Unit, onSelectAll: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<SelectionAction?>(null) }
    val kind = picked.map { it.kind }.distinct().singleOrNull()
    val allArchived = picked.isNotEmpty() && picked.all { archived(catalog, it) }
    Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Clear selection") }
                Text(
                    if (kind != null) "${picked.size} ${plural(kind, picked.size)}" else "${picked.size} selected",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onSelectAll) { Icon(Icons.Filled.SelectAll, contentDescription = "Select all shown") }
                Box {
                    IconButton(onClick = { menu = true }, enabled = picked.isNotEmpty()) { Icon(Icons.Filled.Edit, contentDescription = "Change selected") }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(if (allArchived) "Unarchive" else "Archive") },
                            onClick = {
                                menu = false
                                picked.groupBy { it.kind }.forEach { (k, list) -> vm.setArchived(k, list.map { it.id }, !allArchived) }
                                onClose()
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (kind != null) "Combine into one ${kind.label.lowercase()}…" else "Combine into one…") },
                            enabled = kind != null && picked.size >= 2,
                            onClick = { menu = false; action = SelectionAction.Combine },
                        )
                        CatalogKind.entries.filter { it != kind }.forEach { to ->
                            DropdownMenuItem(
                                text = { Text("Make ${if (picked.size == 1) "it a" else "them"} ${plural(to, picked.size)}…") },
                                enabled = kind != null,
                                onClick = { menu = false; action = SelectionAction.Convert(to) },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Delete…", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; action = SelectionAction.Delete },
                        )
                    }
                }
            }
            Text(
                if (kind == null) "Pick rows of one type (clients, projects or tasks) to combine or convert them."
                else com.timewatch.app.ui.components.SELECTION_HINT,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }
    }
    when (val a = action) {
        SelectionAction.Combine -> if (kind != null) CombineDialog(kind, picked, onDismiss = { action = null }) { keep ->
            action = null
            vm.combine(kind, keep, picked.map { it.id }, onClose)
        }
        is SelectionAction.Convert -> if (kind != null) ConvertDialog(kind, a.to, picked, catalog, onDismiss = { action = null }) { parent ->
            action = null
            vm.convert(kind, picked.map { it.id }, a.to, parent, onClose)
        }
        SelectionAction.Delete -> com.timewatch.app.ui.components.ConfirmDeleteDialog(
            "Delete ${picked.size} ${kind?.let { plural(it, picked.size) } ?: "items"}?",
            "Clients take their projects and tasks with them, projects their tasks. They are removed from the lists; existing time entries and invoices keep them.",
            onConfirm = {
                action = null
                picked.forEach { p ->
                    when (p.kind) {
                        CatalogKind.Client -> vm.deleteClient(p.id)
                        CatalogKind.Project -> vm.deleteProject(p.id)
                        CatalogKind.Task -> vm.deleteTask(p.id)
                    }
                }
                onClose()
            },
            onDismiss = { action = null },
        )
        null -> Unit
    }
}

private fun archived(catalog: Catalog, item: PickedItem) = when (item.kind) {
    CatalogKind.Client -> catalog.client(item.id)?.archived == true
    CatalogKind.Project -> catalog.project(item.id)?.archived == true
    CatalogKind.Task -> catalog.task(item.id)?.archived == true
}

/** Pick which one stays; the others fold into it. */
@Composable
private fun CombineDialog(kind: CatalogKind, picked: List<PickedItem>, onDismiss: () -> Unit, onConfirm: (keepId: String) -> Unit) {
    var keep by remember { mutableStateOf(picked.first().id) }
    val below = when (kind) {
        CatalogKind.Client -> "All their projects, tasks, time entries and invoices are added to it. A project they both have (same name) is kept once, with all its tasks."
        CatalogKind.Project -> "All their tasks and time entries are added to it. E.g. Framing + Roofing and Framing + Trim give Framing, Roofing and Trim."
        CatalogKind.Task -> "All their time entries are added to it."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Combine ${picked.size} ${plural(kind, picked.size)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Keep which one?", style = MaterialTheme.typography.titleSmall)
                picked.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().selectable(keep == item.id, role = Role.RadioButton) { keep = item.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = keep == item.id, onClick = null)
                        Text(item.name, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Hint("$below Only the emptied ${plural(kind, 2)} themselves are removed. Entries keep their rates and amounts, invoiced and paid ones too.")
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(keep) }) { Text("Combine") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Turn the picked rows into another type; asks where they go when the new type needs a parent. */
@Composable
private fun ConvertDialog(
    kind: CatalogKind,
    to: CatalogKind,
    picked: List<PickedItem>,
    catalog: Catalog,
    onDismiss: () -> Unit,
    onConfirm: (parentId: String?) -> Unit,
) {
    val ids = picked.map { it.id }.toSet()
    // A sensible starting parent: the client (or project) they already share.
    val startParent = when {
        to == CatalogKind.Project && kind == CatalogKind.Task ->
            picked.map { catalog.project(catalog.task(it.id)?.projectId)?.clientId }.distinct().singleOrNull()
        to == CatalogKind.Task && kind == CatalogKind.Task -> null
        else -> null
    }
    var parent by remember { mutableStateOf(startParent) }
    val what = plural(kind, picked.size)
    val explain = when (to) {
        CatalogKind.Client -> when (kind) {
            CatalogKind.Project -> "Each becomes a client with the same name; its tasks become that client's projects."
            else -> "Each becomes a client with the same name."
        }
        CatalogKind.Project -> when (kind) {
            CatalogKind.Client -> "Each becomes a project with the same name; its projects become that project's tasks, and their tasks are kept as \"Project – Task\"."
            else -> "Each becomes a project with the same name."
        }
        CatalogKind.Task -> when (kind) {
            CatalogKind.Client -> "Each becomes a task with the same name; what was under it is kept in task names like \"Client – Project – Task\"."
            else -> "Each becomes a task with the same name; its tasks are kept as \"Project – Task\"."
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (picked.size == 1) "Make '${picked[0].name}' a ${to.label.lowercase()}" else "Make ${picked.size} $what ${plural(to, picked.size)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (to) {
                    CatalogKind.Project -> PickerField(
                        label = "For client",
                        options = catalog.activeClients.filter { kind != CatalogKind.Client || it.id !in ids }.map { PickerOption(it.id, it.name) },
                        selectedLabel = catalog.client(parent)?.name,
                        selectedId = parent,
                        onSelect = { parent = it },
                        noneLabel = "No client",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CatalogKind.Task -> PickerField(
                        label = "In project",
                        options = catalog.activeProjects
                            .filter { p -> !(kind == CatalogKind.Project && p.id in ids) && !(kind == CatalogKind.Client && p.clientId in ids) }
                            .map { p -> PickerOption(p.id, catalog.client(p.clientId)?.let { "${p.name} · ${it.name}" } ?: p.name) },
                        selectedLabel = catalog.project(parent)?.name,
                        selectedId = parent,
                        onSelect = { parent = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CatalogKind.Client -> Unit
                }
                Hint(
                    "$explain Existing items with the same name are joined. Time entries move with them and keep their rates and amounts. " +
                        (if (picked.size == 1) "The old $what is deleted." else "The old $what are deleted.") + if (kind == CatalogKind.Client) " Client details (address, phone, email) aren't carried over." else "",
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(parent) }, enabled = to != CatalogKind.Task || parent != null) { Text("Convert") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
