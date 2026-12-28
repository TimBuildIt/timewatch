package com.timewatch.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.AppContainer
import com.timewatch.app.ui.components.ConfirmDeleteDialog
import com.timewatch.app.ui.components.DialogButtonRow
import com.timewatch.app.ui.runAction
import com.timewatch.shared.model.ServerAccount
import kotlinx.coroutines.launch

/**
 * Companies: each keeps its own clients, projects, rates, entries and invoices. Add, rename, hide
 * (left out of every screen) or remove them. The active one (chosen on Home) gets the timer.
 */
@Composable
fun CompaniesSection(container: AppContainer) {
    val companies by container.companies.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val active by container.activeAccountId.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<ServerAccount?>(null) }
    var adding by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Each company has its own clients, projects, rates, entries and invoices. Pick the active one on Home; " +
                "untick a company to hide it everywhere. Backups and imports below cover every company.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        companies.forEach { company ->
            val shown = company.id !in settings.hiddenAccounts
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { editing = company }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = shown, onCheckedChange = { v ->
                    val visibleCount = companies.count { it.id !in settings.hiddenAccounts }
                    when {
                        !v && visibleCount <= 1 -> container.showMessage("At least one company must stay visible.")
                        else -> scope.launch {
                            container.runAction {
                                // Hidden, its timer could no longer be seen or stopped on Home.
                                if (!v && container.timeEntries.running(company.id) != null) {
                                    throw com.timewatch.shared.data.TimeTrackingException("Stop ${company.displayName}'s timer first.")
                                }
                                container.settings.update { s ->
                                    s.copy(hiddenAccounts = if (v) s.hiddenAccounts - company.id else s.hiddenAccounts + company.id)
                                }
                            }
                        }
                    }
                })
                Text(company.displayName, modifier = Modifier.weight(1f), fontWeight = if (company.id == active) FontWeight.SemiBold else null)
                if (company.id == active) {
                    Surface(color = MaterialTheme.colorScheme.primary, contentColor = Color.Black) {
                        Text("Active", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                IconButton(onClick = { editing = company }) { Icon(Icons.Filled.Edit, contentDescription = "Edit ${company.displayName}") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
        Button(onClick = { adding = true }, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(top = 4.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Add company")
        }
    }

    if (adding) {
        CompanyDialog(null, onDismiss = { adding = false }, onSave = { name ->
            scope.launch {
                if (container.runAction { container.accounts.add(name) }) {
                    adding = false
                    container.showMessage("$name added. Pick it on Home to start tracking for it. Its address and logo go under Settings › Invoices.")
                }
            }
        })
    }
    editing?.let { company ->
        var confirmDelete by remember(company.id) { mutableStateOf(false) }
        CompanyDialog(
            company,
            onDismiss = { editing = null },
            onSave = { name -> scope.launch { if (container.runAction { container.accounts.rename(company.id, name) }) editing = null } },
            onDelete = { confirmDelete = true },
        )
        if (confirmDelete) {
            ConfirmDeleteDialog(
                title = "Remove ${company.displayName}?",
                text = "Its clients, projects, entries and invoices disappear from the app. They are not erased: they stay in the " +
                    "database file and in backups.",
                deleteLabel = "Remove",
                onConfirm = {
                    confirmDelete = false
                    scope.launch {
                        if (container.runAction { container.accounts.delete(company.id) }) {
                            editing = null
                            container.showMessage("${company.displayName} removed")
                        }
                    }
                },
                onDismiss = { confirmDelete = false },
            )
        }
    }
}

@Composable
private fun CompanyDialog(company: ServerAccount?, onDismiss: () -> Unit, onSave: (String) -> Unit, onDelete: (() -> Unit)? = null) {
    var name by remember { mutableStateOf(company?.displayName ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (company == null) "Add company" else "Edit company") },
        text = {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = {
            DialogButtonRow(onDelete = onDelete, deleteLabel = "Remove") {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(enabled = name.isNotBlank(), onClick = { onSave(name) }) { Text("Save") }
            }
        },
    )
}
