package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** A chip that opens a menu: "Client: Acme ▾". [allLabel] (if set) clears the choice. */
@Composable
fun FilterMenuChip(
    title: String,
    options: List<PickerOption>,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    allLabel: String? = "All",
    /** A search box at the top of the menu (on by default for long lists). */
    searchable: Boolean = options.size > 6,
) {
    var open by remember { mutableStateOf(false) }
    var query by remember(open) { mutableStateOf("") }
    val choices: List<String?> = (if (allLabel != null) listOf<String?>(null) else emptyList()) + options.map { it.id }
    val index = choices.indexOf(selectedId).coerceAtLeast(0)
    val selected = options.firstOrNull { it.id == selectedId }
    Box {
        FilterChip(
            selected = selected != null && allLabel != null,
            onClick = { open = true },
            modifier = Modifier.swipeAdjust(index, 40.dp, { i, n -> (i + n).coerceIn(0, choices.lastIndex) }) { i -> onSelect(choices[i]) },
            label = { Text(if (selected != null) "$title: ${selected.label}" else title, maxLines = 1) },
            trailingIcon = { ExpandArrow(open, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (searchable) MenuSearch(query) { query = it }
            if (allLabel != null && query.isBlank()) {
                DropdownMenuItem(text = { Text(allLabel) }, onClick = { onSelect(null); open = false })
            }
            options.filter { it.label.contains(query.trim(), ignoreCase = true) }.forEach { option ->
                DropdownMenuItem(text = { Text(option.label) }, onClick = { onSelect(option.id); open = false })
            }
        }
    }
}

/**
 * A filter chip with a checkbox menu (any number of options). The chip only shows [title];
 * it is highlighted while anything is selected.
 */
@Composable
fun MultiFilterChip(
    title: String,
    options: List<PickerOption>,
    selected: List<String>,
    /** A search box at the top of the menu; off only for short fixed lists like Status. */
    searchable: Boolean = true,
    onChange: (List<String>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var query by remember(open) { mutableStateOf("") }
    Box {
        FilterChip(
            selected = selected.isNotEmpty(),
            onClick = { open = true },
            label = { Text(title, maxLines = 1) },
            trailingIcon = { ExpandArrow(open, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (options.isEmpty()) {
                DropdownMenuItem(text = { Text("Nothing here to filter by") }, enabled = false, onClick = {})
            } else if (searchable) MenuSearch(query) { query = it }
            val shown = options.filter { it.label.contains(query.trim(), ignoreCase = true) }
            if (options.isNotEmpty() && shown.isEmpty()) {
                DropdownMenuItem(text = { Text("Nothing matches") }, enabled = false, onClick = {})
            }
            shown.forEach { option ->
                val checked = option.id in selected
                DropdownMenuItem(
                    leadingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
                    text = { Text(option.label) },
                    onClick = { onChange(if (checked) selected - option.id else selected + option.id) },
                )
            }
            if (selected.isNotEmpty()) {
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Clear") }, onClick = { onChange(emptyList()); open = false })
            }
        }
    }
}

/** The search box at the top of a filter menu. */
@Composable
private fun MenuSearch(query: String, onChange: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text("Search") },
        leadingIcon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Search, contentDescription = null) },
        singleLine = true,
        shape = androidx.compose.material3.MaterialTheme.shapes.small,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).width(260.dp),
    )
}
