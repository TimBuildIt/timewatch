package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.window.PopupProperties
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

data class PickerOption(val id: String, val label: String)

/**
 * A dropdown. Tapping opens the list without the keyboard; swiping sideways steps through the
 * choices. The list starts with a search box that filters it; when [onAdd] is set, a + button next
 * to the search box creates a new item from what was typed.
 *
 * @param selectedLabel label of the current value (works for deleted items too); null = nothing chosen.
 * @param selectedId id of the current value, used to step through choices when swiping.
 * @param onAdd creates an item from the typed text; null disables adding.
 * @param addLabel description of adding [text], or null when [text] can't be added (then [addHint] shows).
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
    enabled: Boolean = true,
) {
    val focus = LocalFocusManager.current
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    fun close() {
        expanded = false
        query = ""
        focus.clearFocus()
    }

    val clean = query.trim()
    val filtered = if (clean.isEmpty()) options else options.filter { it.label.contains(clean, ignoreCase = true) }
    val exact = options.firstOrNull { it.label.equals(clean, ignoreCase = true) }
    val addText = if (onAdd != null && clean.isNotEmpty() && exact == null) addLabel(clean) else null

    fun add() {
        when {
            exact != null -> onSelect(exact.id)
            addText != null -> onAdd?.invoke(clean)
            else -> return
        }
        close()
    }

    // Done on the keyboard: an exact match, the only match, or a new item.
    fun submit() {
        val only = filtered.singleOrNull()
        when {
            exact != null -> add()
            only != null -> { onSelect(only.id); close() }
            addText != null -> add()
        }
    }

    // Swipe order: "none" first (when allowed), then the options as listed.
    val choices: List<String?> = (if (noneLabel != null) listOf<String?>(null) else emptyList()) + options.map { it.id }
    val index = choices.indexOf(selectedId).coerceAtLeast(0)

    // A plain menu in a focusable popup, so the search box can bring up the keyboard when tapped.
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    var anchorWidth by remember { mutableIntStateOf(0) }
    Box(modifier) {
        OutlinedTextField(
            value = selectedLabel.orEmpty(),
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label, maxLines = 1) },
            placeholder = noneLabel?.let { { Text(it, maxLines = 1) } },
            singleLine = true,
            trailingIcon = { ExpandArrow(expanded) },
            modifier = Modifier.fillMaxWidth().onSizeChanged { anchorWidth = it.width },
        )
        // Taps and swipes go to this layer over the field, so the field itself never takes the keyboard.
        Box(
            Modifier
                .matchParentSize()
                .padding(top = 8.dp)
                .then(
                    if (choices.size < 2 || !enabled) Modifier
                    else Modifier.swipeAdjust(index, 48.dp, { i, n -> (i + n).coerceIn(0, choices.lastIndex) }) { i ->
                        if (i != choices.indexOf(selectedId)) onSelect(choices[i])
                    },
                )
                .clickable(enabled = enabled, interactionSource = null, indication = null) { expanded = true },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = ::close,
            properties = PopupProperties(focusable = true),
            modifier = Modifier.width(with(density) { anchorWidth.toDp() }.coerceAtLeast(200.dp)).heightIn(max = 420.dp),
        ) {
            // Search box (only takes the keyboard when tapped), with + to create a new item.
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(if (onAdd != null) addHint.ifEmpty { "Search or add" } else "Search", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) keyboard?.show() },
                )
                if (onAdd != null) {
                    FilledIconButton(
                        onClick = ::add,
                        enabled = addText != null || exact != null,
                        shape = MaterialTheme.shapes.small,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.padding(start = 6.dp),
                    ) { Icon(Icons.Filled.Add, contentDescription = addText ?: "Add new") }
                }
            }
            when {
                addText != null -> Text(
                    "+ $addText",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
                onAdd != null && clean.isNotEmpty() && exact == null && addHint.isNotEmpty() -> Text(
                    addHint,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            HorizontalDivider()
            if (noneLabel != null && clean.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(noneLabel, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = {
                        onSelect(null)
                        close()
                    },
                )
            }
            filtered.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label, fontWeight = if (option.id == selectedId) FontWeight.Bold else null) },
                    onClick = {
                        onSelect(option.id)
                        close()
                    },
                )
            }
            if (filtered.isEmpty()) {
                DropdownMenuItem(text = { Text(if (options.isEmpty()) "Nothing here yet" else "No matches") }, enabled = false, onClick = {})
            }
        }
    }
}
