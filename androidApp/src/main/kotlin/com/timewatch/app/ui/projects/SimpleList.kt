package com.timewatch.app.ui.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.components.AddFab
import com.timewatch.app.ui.components.FilterMenuChip
import com.timewatch.app.ui.components.ListSelectionBar
import com.timewatch.app.ui.components.ListToolsPanel
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.app.ui.components.pullToReveal
import com.timewatch.app.ui.components.rememberListSelection
import com.timewatch.app.ui.components.rememberListTools
import com.timewatch.app.ui.components.sideClickable

/** Order of a list of rates (by amount or name). */
enum class AmountSort(val label: String) { Amount("Amount"), Name("Name") }

/**
 * A list of rates / mileage rates / taxes, laid out like every other list: pull down for search and sort,
 * long-press to select (left side: one, right side: a range), + to add.
 */
@Composable
fun <T> SimpleCatalogList(
    key: String,
    all: List<T>,
    id: (T) -> String,
    name: (T) -> String,
    amount: (T) -> Long,
    supporting: (T) -> String,
    headline: @Composable (T) -> Unit,
    emptyText: String,
    searchHint: String,
    addLabel: String,
    onAdd: () -> Unit,
    onOpen: (T) -> Unit,
    onDelete: (List<String>) -> Unit,
    footer: LazyListScope.(selecting: Boolean) -> Unit = {},
) {
    val tools = rememberListTools(key)
    var sort by rememberSaveable(key) { mutableStateOf(AmountSort.Amount) }
    var descending by rememberSaveable(key) { mutableStateOf(false) }
    val sel = rememberListSelection(key)
    var confirmDelete by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = sel.active && com.timewatch.app.ui.LocalTabShown.current) { sel.clear() }
    val shown = all.filter { tools.matches(name(it), supporting(it)) }.let { list ->
        when (sort) {
            AmountSort.Amount -> list.sortedBy(amount)
            AmountSort.Name -> list.sortedBy { name(it).lowercase() }
        }.let { if (descending) it.reversed() else it }
    }
    val order = shown.map(id)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val filtered = sort != AmountSort.Amount || descending
    if (filtered || tools.query.isNotBlank()) tools.shown = true

    Column(Modifier.fillMaxSize()) {
        if (sel.active) {
            ListSelectionBar(sel.count, "selected", onClose = { sel.clear() }, onSelectAll = { sel.addAll(order) }) {
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete selected") }
            }
        }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.pullToReveal(tools), state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
                if (tools.shown) item(key = "tools") {
                    ListToolsPanel(tools, searchHint, filtered, onClear = { sort = AmountSort.Amount; descending = false }) {
                        com.timewatch.app.ui.components.SortChip(
                            AmountSort.entries.map { com.timewatch.app.ui.components.SortOption(it.name, it.label, false) },
                            sort.name,
                            descending,
                            { o -> sort = AmountSort.valueOf(o.id); descending = false },
                            { descending = !descending },
                        )
                    }
                }
                if (shown.isEmpty()) {
                    item {
                        Text(
                            if (all.isEmpty()) emptyText else "Nothing matches.",
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(shown, key = id) { item ->
                    val itemId = id(item)
                    ListItem(
                        headlineContent = { headline(item) },
                        supportingContent = { Text(supporting(item)) },
                        colors = if (sel.has(itemId)) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.primaryContainer) else ListItemDefaults.colors(),
                        modifier = Modifier.sideClickable({ sel.longPress(itemId) }) { right ->
                            if (sel.active) sel.tap(itemId, right, order) else onOpen(item)
                        },
                    )
                    HorizontalDivider()
                }
                footer(sel.active)
            }
            // The scroll slider's popup: the name, or the amount when sorted by amount.
            com.timewatch.app.ui.components.FastScroller(listState, Modifier.align(Alignment.TopEnd)) { key ->
                shown.firstOrNull { id(it) == key }?.let { if (sort == AmountSort.Name) name(it) else supporting(it) }
            }
            if (!sel.active) AddFab(addLabel, Modifier.align(Alignment.BottomEnd).padding(16.dp), onClick = onAdd)
        }
    }
    if (confirmDelete) {
        com.timewatch.app.ui.components.ConfirmDeleteDialog(
            title = "Delete ${sel.count} selected?",
            text = "They are removed from the lists. Existing time entries keep the amounts they were recorded with.",
            onConfirm = { confirmDelete = false; onDelete(sel.ids); sel.clear() },
            onDismiss = { confirmDelete = false },
        )
    }
}
