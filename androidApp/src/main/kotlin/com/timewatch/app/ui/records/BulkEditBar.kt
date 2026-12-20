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
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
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

/** Bar shown while entries are selected: count, select all, edit (client, project, rate, status), delete. */
@Composable
fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onInvoice: (() -> Unit)? = null,
) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Clear selection") }
                Text("$count selected", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onSelectAll) { Icon(Icons.Filled.SelectAll, contentDescription = "Select all shown") }
                if (onInvoice != null) IconButton(onClick = onInvoice) { Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = "Invoice selected") }
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Change client, project, rate or status") }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete selected") }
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
fun BulkEditDialog(
    selected: List<TimeEntry>,
    companyCatalog: Catalog?,
    currency: String,
    /** Adds new clients, projects, tasks and rates (to the entries' company) right from the fields. */
    catalogVm: com.timewatch.app.ui.CatalogViewModel,
    onApply: (BulkEdit, BillingStatus?) -> Unit, onDismiss: () -> Unit) {
    var edit by remember { mutableStateOf(BulkEdit()) }
    // Null when the entries are from different companies: then only the status can change.
    val catalog = companyCatalog ?: Catalog()
    var status by remember { mutableStateOf<BillingStatus?>(null) }
    val account = selected.map { it.accountId }.distinct().singleOrNull()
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
                if (companyCatalog == null) {
                    Text(
                        "These entries are from more than one company, so only the status can be changed together.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                Field(
                    "Client", catalog.activeClients.map { PickerOption(it.id, it.name) }, clientKnown, clientId, catalog.client(clientId)?.name,
                    onAdd = { name -> catalogVm.addClient(name, account = account) { id -> edit = edit.copy(clientId = Change.Set(id)) } },
                ) {
                    edit = edit.copy(clientId = Change.Set(it))
                }
                val projects = catalog.projectsFor(if (clientKnown) clientId else null).map { p ->
                    PickerOption(p.id, catalog.client(p.clientId)?.let { "${p.name} · ${it.name}" } ?: p.name)
                }
                Field("Project", projects, projectKnown, projectId, catalog.project(projectId)?.name,
                    onAdd = { name ->
                        val owner = if (clientKnown) clientId else null
                        catalogVm.addProject(name, owner, account = account) { id -> edit = edit.copy(projectId = Change.Set(id)) }
                    },
                ) { id ->
                    val owner = catalog.project(id)?.clientId
                    edit = edit.copy(projectId = Change.Set(id), clientId = if (owner != null) Change.Set(owner) else edit.clientId)
                }
                val tasks = catalog.activeTasks.filter { !projectKnown || it.projectId == null || it.projectId == projectId }
                    .map { t -> PickerOption(t.id, catalog.project(t.projectId)?.let { "${t.name} · ${it.name}" } ?: t.name) }
                Field(
                    "Task", tasks, taskKnown, taskId, catalog.task(taskId)?.name,
                    onAdd = { name ->
                        if (projectKnown && projectId != null) catalogVm.addTask(name, projectId, account = account) { id -> edit = edit.copy(taskId = Change.Set(id)) }
                    },
                    addLabel = { text -> if (projectKnown && projectId != null) "Add \"$text\"" else null },
                    addHint = "Pick one project first to add tasks",
                ) { edit = edit.copy(taskId = Change.Set(it)) }
                Field("Rate", catalog.ratesFor(if (clientKnown) clientId else null, if (projectKnown) projectId else null, if (taskKnown) taskId else null).map { PickerOption(it.id, it.label(currency)) }, rateKnown, rateId, catalog.rate(rateId)?.label(currency),
                    onAdd = { text ->
                        com.timewatch.shared.money.RateInput.parse(text)?.let { input ->
                            catalogVm.addRate(input, account = account) { id -> edit = edit.copy(rateId = Change.Set(id)) }
                        }
                    },
                    addLabel = { text -> com.timewatch.shared.money.RateInput.parse(text)?.let { val amount = com.timewatch.shared.money.formatMoney(it.hourlyCents, currency) + "/h"; "Add rate " + if (it.name.isBlank()) amount else "${it.name} · $amount" } },
                    addHint = "Type a name and amount, e.g. Overtime 85",
                ) {
                    edit = edit.copy(rateId = Change.Set(it))
                }
                Text(
                    "A new rate is copied onto the entries; paid entries keep the amount they were paid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                }
                val sharedStatus = selected.map { it.billingStatus }.distinct().singleOrNull()
                PickerField(
                    label = "Status",
                    options = BillingStatus.entries.map { PickerOption(it.name, if (it == BillingStatus.Unbilled) "Not invoiced" else it.label) },
                    selectedLabel = (status ?: sharedStatus)?.let { if (it == BillingStatus.Unbilled) "Not invoiced" else it.label } ?: "(mixed)",
                    selectedId = (status ?: sharedStatus)?.name ?: KEEP,
                    onSelect = { id -> status = BillingStatus.entries.firstOrNull { it.name == id } },
                    noneLabel = null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(enabled = !edit.isEmpty || status != null, onClick = { onApply(edit, status) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Field(
    label: String,
    options: List<PickerOption>,
    known: Boolean,
    id: String?,
    name: String?,
    onAdd: ((String) -> Unit)? = null,
    addLabel: (String) -> String? = { "Add \"$it\"" },
    addHint: String = "",
    onPick: (String?) -> Unit,
) {
    Box {
        PickerField(
            label = label,
            options = options,
            selectedLabel = if (known) name else "(mixed)",
            selectedId = if (known) id else KEEP,
            onSelect = onPick,
            noneLabel = "None",
            onAdd = onAdd,
            addLabel = addLabel,
            addHint = addHint,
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
