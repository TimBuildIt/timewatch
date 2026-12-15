package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

data class PickerOption(val id: String, val label: String)

/**
 * A dropdown. Tapping opens the list without the keyboard; swiping sideways steps through the
 * choices. When [onAdd] is set, the list starts with "Add new…", which turns the field into a text
 * box (and only then shows the keyboard) to type a new line item.
 *
 * @param selectedLabel label of the current value (works for deleted items too); null = nothing chosen.
 * @param selectedId id of the current value, used to step through choices when swiping.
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
    selectedId: String? = options.firstOrNull { it.label == selectedLabel }?.id,
) {
    val focus = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var expanded by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }

    fun close() {
        expanded = false
        adding = false
        text = ""
        focus.clearFocus()
    }

    // While adding, the menu stays closed: an open menu would take the keyboard focus from the field.
    LaunchedEffect(adding) { if (adding) focusRequester.requestFocus() }
    val addText = if (adding && onAdd != null && text.isNotBlank()) addLabel(text.trim()) else null
    fun submitAdd() {
        val clean = text.trim()
        val existing = options.firstOrNull { it.label.equals(clean, ignoreCase = true) }
        when {
            existing != null -> { onSelect(existing.id); close() }
            addText != null -> { onAdd?.invoke(clean); close() }
        }
    }

    // Swipe order: "none" first (when allowed), then the options as listed.
    val choices: List<String?> = (if (noneLabel != null) listOf<String?>(null) else emptyList()) + options.map { it.id }
    val index = choices.indexOf(selectedId).coerceAtLeast(0)

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (adding) Unit else if (it) expanded = true else close() }, modifier = modifier) {
        OutlinedTextField(
            value = if (adding) text else selectedLabel.orEmpty(),
            onValueChange = { text = it },
            readOnly = !adding,
            label = { Text(if (adding) "New ${label.substringBefore(" (").lowercase()}" else label, maxLines = 1) },
            placeholder = (if (adding) addHint.ifEmpty { "Type a name" } else noneLabel)?.let { { Text(it, maxLines = 1) } },
            supportingText = if (adding && text.isNotBlank() && addText == null && options.none { it.label.equals(text.trim(), ignoreCase = true) }) ({ Text(addHint) }) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submitAdd() }),
            singleLine = true,
            trailingIcon = {
                if (adding) {
                    Row {
                        IconButton(onClick = ::submitAdd, enabled = addText != null || options.any { it.label.equals(text.trim(), ignoreCase = true) }) {
                            Icon(Icons.Filled.Check, contentDescription = "Add")
                        }
                        IconButton(onClick = ::close) { Icon(Icons.Filled.Close, contentDescription = "Cancel adding") }
                    }
                } else {
                    ExpandArrow(expanded)
                }
            },
            modifier = Modifier
                .menuAnchor(if (adding) MenuAnchorType.PrimaryEditable else MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .then(
                    if (adding || choices.size < 2) Modifier
                    else Modifier.swipeAdjust(index, 48.dp, { i, n -> (i + n).coerceIn(0, choices.lastIndex) }) { i ->
                        if (i != choices.indexOf(selectedId)) onSelect(choices[i])
                    },
                ),
        )
        ExposedDropdownMenu(expanded = expanded && !adding, onDismissRequest = ::close) {
            if (onAdd != null) {
                DropdownMenuItem(
                    text = { Text("Add new…", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = {
                        expanded = false
                        adding = true
                        text = ""
                    },
                )
                HorizontalDivider()
            }
            if (noneLabel != null) {
                DropdownMenuItem(
                    text = { Text(noneLabel, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = {
                        onSelect(null)
                        close()
                    },
                )
            }
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label, fontWeight = if (option.id == selectedId) FontWeight.Bold else null) },
                    onClick = {
                        onSelect(option.id)
                        close()
                    },
                )
            }
            if (options.isEmpty()) {
                DropdownMenuItem(text = { Text("Nothing here yet") }, enabled = false, onClick = {})
            }
        }
    }
}
