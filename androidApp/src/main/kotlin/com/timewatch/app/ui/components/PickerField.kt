package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontStyle

data class PickerOption(val id: String, val label: String)

/**
 * A dropdown you can type into. Typing filters the list; if nothing matches exactly,
 * the first item offers to add what was typed as a new line item.
 *
 * @param selectedLabel label of the current value (works for deleted items too); null = nothing chosen.
 * @param onAdd creates an item from the typed text; null disables adding.
 * @param addLabel menu text for adding [text], or null when [text] can't be added (then [addHint] shows).
 */
@Composable
fun PickerField(
    label: String,
    options: List<PickerOption>,
    selectedLabel: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    noneLabel: String? = "None",
    onAdd: ((String) -> Unit)? = null,
    addLabel: (String) -> String? = { "Add \"$it\"" },
    addHint: String = "",
) {
    val focus = LocalFocusManager.current
    var expanded by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var text by remember(selectedLabel) { mutableStateOf(selectedLabel.orEmpty()) }

    fun close() {
        expanded = false
        typing = false
        text = selectedLabel.orEmpty()
    }

    // After a choice, drop focus so the keyboard closes and the field shows the chosen value.
    fun done() {
        expanded = false
        typing = false
        focus.clearFocus()
    }

    val query = if (typing) text.trim() else ""
    val filtered = if (query.isEmpty()) options else options.filter { it.label.contains(query, ignoreCase = true) }
    val exactMatch = options.any { it.label.equals(query, ignoreCase = true) }

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (it) expanded = true else close() }, modifier = modifier) {
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                typing = true
                expanded = true
            },
            label = { Text(label, maxLines = 1) },
            placeholder = noneLabel?.let { { Text(it, maxLines = 1) } },
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = ::close) {
            if (onAdd != null && query.isNotEmpty() && !exactMatch) {
                val add = addLabel(query)
                DropdownMenuItem(
                    text = { Text(add ?: addHint, fontStyle = if (add == null) FontStyle.Italic else null) },
                    leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    enabled = add != null,
                    onClick = {
                        onAdd(query)
                        done()
                    },
                )
            }
            if (noneLabel != null && query.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(noneLabel, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = {
                        onSelect(null)
                        done()
                        text = ""
                    },
                )
            }
            filtered.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        onSelect(option.id)
                        done()
                        text = option.label
                    },
                )
            }
            if (filtered.isEmpty() && onAdd == null) {
                DropdownMenuItem(text = { Text("No matches") }, enabled = false, onClick = {})
            }
        }
    }
}
