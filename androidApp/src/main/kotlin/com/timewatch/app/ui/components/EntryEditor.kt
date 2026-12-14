package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.Fmt
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.WorkSelection
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.hours

/** What the entry editor is open for. */
sealed interface EditTarget {
    data object New : EditTarget
    data class Existing(val entry: TimeEntry) : EditTarget
}

/** Add/edit/delete dialog wired to [EntriesViewModel]. Closes itself only when the save succeeded. */
@Composable
fun EntryEditor(
    target: EditTarget,
    vm: EntriesViewModel,
    catalogVm: CatalogViewModel,
    catalog: Catalog,
    currency: String,
    timeZone: TimeZone,
    onClose: () -> Unit,
    newWork: WorkSelection = WorkSelection.NONE,
) {
    val existing = (target as? EditTarget.Existing)?.entry
    val initialStart: LocalDateTime
    val initialEnd: LocalDateTime?
    if (existing != null) {
        initialStart = existing.start.toLocalDateTime(timeZone)
        initialEnd = existing.end?.toLocalDateTime(timeZone)
    } else {
        val now = Clock.System.now().toLocalDateTime(timeZone)
        val end = LocalDateTime(now.date, kotlinx.datetime.LocalTime(now.hour, now.minute))
        initialEnd = end
        initialStart = end.toInstant(timeZone).minus(1.hours).toLocalDateTime(timeZone)
    }

    var start by remember { mutableStateOf(initialStart) }
    var end by remember { mutableStateOf(initialEnd) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var work by remember { mutableStateOf(existing?.work ?: newWork) }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (existing == null) "Add entry" else "Edit entry") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                DateTimeRow("Start", start) { start = it }
                val currentEnd = end
                if (currentEnd != null) {
                    DateTimeRow("End", currentEnd) { end = it }
                } else {
                    Text("End: still running", style = MaterialTheme.typography.bodyMedium)
                }
                WorkSelectors(catalog, work, currency, catalogVm, onChange = { work = it }, twoColumns = false)
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.save(existing?.id, start.toInstant(timeZone), end?.toInstant(timeZone), note, work, onSaved = onClose)
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (existing != null) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this entry?") },
            text = { Text("${Fmt.dayLong(initialStart.date)}, ${Fmt.time(initialStart.time)}") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.delete(existing.id, onDeleted = onClose)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DateTimeRow(label: String, value: LocalDateTime, onChange: (LocalDateTime) -> Unit) {
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, modifier = Modifier.width(40.dp))
        OutlinedButton(onClick = { pickDate = true }, shape = MaterialTheme.shapes.small) { Text(Fmt.dayShort(value.date)) }
        OutlinedButton(onClick = { pickTime = true }, shape = MaterialTheme.shapes.small) { Text(Fmt.time(value.time)) }
    }
    if (pickDate) {
        DatePickerDialogFor(value.date, onPick = { onChange(LocalDateTime(it, value.time)) }, onDismiss = { pickDate = false })
    }
    if (pickTime) {
        TimePickerDialogFor(label, value.time, onPick = { onChange(LocalDateTime(value.date, it)) }, onDismiss = { pickTime = false })
    }
}
