package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.money.RateInput
import com.timewatch.shared.money.formatMoney

/** Client / Project / Task / Rate pickers in a 2×2 grid. Each can add a new item by typing. */
@Composable
fun WorkSelectors(
    catalog: Catalog,
    work: WorkSelection,
    currency: String,
    catalogVm: CatalogViewModel,
    onChange: (WorkSelection) -> Unit,
    modifier: Modifier = Modifier,
    twoColumns: Boolean = true,
    /** Company that new clients, projects, tasks and rates go to; null = the working company. */
    accountId: String? = null,
    /** Leaves archived clients, projects and tasks out of the lists (the Home screen). */
    hideArchived: Boolean = false,
) {
    val clientName = { id: String? -> catalog.client(id)?.name }
    Pairs(modifier, twoColumns, {
            PickerField(
                label = "Client",
                options = catalog.activeClients.filter { !hideArchived || !it.archived }.map { PickerOption(it.id, it.name) },
                selectedLabel = catalog.client(work.clientId)?.name,
                selectedId = work.clientId,
                onSelect = { onChange(work.withClient(it, catalog)) },
                onAdd = { name -> catalogVm.addClient(name, account = accountId) { id -> onChange(work.withClient(id, catalog)) } },
                modifier = it,
            )
        }, {
            PickerField(
                label = "Project (optional)",
                options = catalog.projectsFor(work.clientId).filter { p -> !hideArchived || (!p.archived && catalog.client(p.clientId)?.archived != true) }.map { p ->
                    val owner = if (work.clientId == null) clientName(p.clientId) else null
                    PickerOption(p.id, if (owner != null) "${p.name} · $owner" else p.name)
                },
                selectedLabel = catalog.project(work.projectId)?.name,
                selectedId = work.projectId,
                onSelect = { onChange(work.withProject(it, catalog)) },
                onAdd = { name ->
                    catalogVm.addProject(name, work.clientId, account = accountId) { id -> onChange(work.copy(projectId = id)) }
                },
                modifier = it,
            )
        }, {
            PickerField(
                label = "Task (optional)",
                options = catalog.tasksFor(work.projectId).filter { !hideArchived || !it.archived }.map { PickerOption(it.id, it.name) },
                selectedLabel = catalog.task(work.taskId)?.name,
                selectedId = work.taskId,
                onSelect = { onChange(work.withTask(it, catalog)) },
                onAdd = { name ->
                    work.projectId?.let { project -> catalogVm.addTask(name, project, account = accountId) { id -> onChange(work.copy(taskId = id)) } }
                },
                addLabel = { text -> if (work.projectId == null) null else "Add \"$text\"" },
                addHint = "Pick a project first to add tasks",
                modifier = it,
            )
        }, {
            PickerField(
                label = "Rate",
                options = catalog.ratesFor(work.clientId, work.projectId, work.taskId).map { PickerOption(it.id, it.label(currency)) },
                selectedLabel = catalog.rate(work.rateId)?.label(currency),
                selectedId = work.rateId,
                onSelect = { onChange(work.withRate(it)) },
                onAdd = { text ->
                    RateInput.parse(text)?.let { input ->
                        catalogVm.addRate(input, account = accountId) { id -> onChange(work.withRate(id)) }
                    }
                },
                addLabel = { text ->
                    RateInput.parse(text)?.let { input ->
                        val amount = "${formatMoney(input.hourlyCents, currency)}/h"
                        "Add rate " + if (input.name.isBlank()) amount else "${input.name} · $amount"
                    }
                },
                addHint = "Type a name and amount, e.g. Overtime 85",
                modifier = it,
            )
        })
}

/** Lays out four fields as a 2×2 grid, or one per row. */
@Composable
private fun Pairs(modifier: Modifier, twoColumns: Boolean, vararg fields: @Composable (Modifier) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (twoColumns) {
            fields.toList().chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { it(Modifier.weight(1f)) }
                }
            }
        } else {
            fields.forEach { it(Modifier.fillMaxWidth()) }
        }
    }
}
