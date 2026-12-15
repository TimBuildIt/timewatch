package com.timewatch.app.ui.records

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.components.PickerField
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.app.ui.components.color
import com.timewatch.shared.data.BulkEdit
import com.timewatch.shared.data.Change
import com.timewatch.shared.model.BillingStatus
import com.timewatch.app.ui.components.DialogButtonRow
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.TimeEntry

/** Bar shown while entries are selected: count, select all, status menu, edit, delete. */
@Composable
fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onStatus: (BillingStatus) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Clear selection") }
                Text("$count selected", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onSelectAll) { Icon(Icons.Filled.SelectAll, contentDescription = "Select all shown") }
                StatusMenu(onStatus)
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Change client, project, rate") }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete selected") }
            }
        }
    }
}

/** "Status" dropdown: sets the billing status of the selected entries. */
@Composable
private fun StatusMenu(onStatus: (BillingStatus) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("Status", color = MaterialTheme.colorScheme.onPrimaryContainer)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            BillingStatus.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(if (s == BillingStatus.Unbilled) "Not invoiced" else s.label) },
                    leadingIcon = { Box(Modifier.size(14.dp).background(s.color())) },
                    onClick = { open = false; onStatus(s) },
                )
            }
        }
    }
}

/**
 * Some selected entries are invoiced or paid: change them all, only the ones not invoiced yet, or nothing.
 */
@Composable
fun LockedEntriesDialog(title: String, lockedCount: Int, unlockedCount: Int, onAll: () -> Unit, onUninvoicedOnly: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$title?") },
        text = {
            Text(
                "$lockedCount of the selected ${if (lockedCount == 1) "entry is" else "entries are"} already invoiced or paid. " +
                    "Changing them doesn't change invoices that were already made.",
            )
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                TextButton(onClick = onAll) { Text("Modify all ${lockedCount + unlockedCount}") }
                TextButton(enabled = unlockedCount > 0, onClick = onUninvoicedOnly) { Text("Modify not invoiced only ($unlockedCount)") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

private const val KEEP = "\u0000keep"

/**
 * Change client / project / task / rate of the selected entries. A field shows the shared value when
 * all selected entries agree, or "(mixed)" — and is only changed when the user picks something.
 */
@Composable
fun BulkEditDialog(selected: List<TimeEntry>, catalog: Catalog, currency: String, onApply: (BulkEdit) -> Unit, onDismiss: () -> Unit) {
    var edit by remember { mutableStateOf(BulkEdit()) }
    fun <T> shared(values: List<T>): T? = values.distinct().singleOrNull()
    fun <T> current(change: Change<T>, values: List<T>): Pair<Boolean, T?> =
        if (change is Change.Set) true to change.value else (values.distinct().size == 1) to shared(values)

    val (clientKnown, clientId) = current(edit.clientId, selected.map { it.work.clientId })
    val (projectKnown, projectId) = current(edit.projectId, selected.map { it.work.projectId })
    val (taskKnown, taskId) = current(edit.taskId, selected.map { it.work.taskId })
    val (rateKnown, rateId) = current(edit.rateId, selected.map { it.work.rateId })

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change ${selected.size} entries") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Only what you change here is changed. \"(mixed)\" means the entries differ and stay as they are.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Field("Client", catalog.activeClients.map { PickerOption(it.id, it.name) }, clientKnown, clientId, catalog.client(clientId)?.name) {
                    edit = edit.copy(clientId = Change.Set(it))
                }
                val projects = catalog.projectsFor(if (clientKnown) clientId else null).map { p ->
                    PickerOption(p.id, catalog.client(p.clientId)?.let { "${p.name} · ${it.name}" } ?: p.name)
                }
                Field("Project", projects, projectKnown, projectId, catalog.project(projectId)?.name) { id ->
                    val owner = catalog.project(id)?.clientId
                    edit = edit.copy(projectId = Change.Set(id), clientId = if (owner != null) Change.Set(owner) else edit.clientId)
                }
                val tasks = catalog.activeTasks.filter { !projectKnown || it.projectId == null || it.projectId == projectId }
                    .map { t -> PickerOption(t.id, catalog.project(t.projectId)?.let { "${t.name} · ${it.name}" } ?: t.name) }
                Field("Task", tasks, taskKnown, taskId, catalog.task(taskId)?.name) { edit = edit.copy(taskId = Change.Set(it)) }
                Field("Rate", catalog.activeRates.map { PickerOption(it.id, it.label(currency)) }, rateKnown, rateId, catalog.rate(rateId)?.label(currency)) {
                    edit = edit.copy(rateId = Change.Set(it))
                }
                Text(
                    "A new rate is copied onto the entries; paid entries keep the amount they were paid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(enabled = !edit.isEmpty, onClick = { onApply(edit) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Field(label: String, options: List<PickerOption>, known: Boolean, id: String?, name: String?, onPick: (String?) -> Unit) {
    Box {
        PickerField(
            label = label,
            options = options,
            selectedLabel = if (known) name else "(mixed)",
            selectedId = if (known) id else KEEP,
            onSelect = onPick,
            noneLabel = "None",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun ConfirmDeleteMany(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete $count ${if (count == 1) "entry" else "entries"}?") },
        text = { Text("They are removed from all lists and totals.") },
        confirmButton = {
            DialogButtonRow(onDelete = onConfirm) { TextButton(onClick = onDismiss) { Text("Cancel") } }
        },
    )
}
