package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.graphics.Color
import com.timewatch.shared.model.BillingStatus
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
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.padding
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
    val initialBreak = existing?.let { e -> e.breakMinutes + e.pauses.filter { it.end != null }.sumOf { (it.end!! - it.start).inWholeMinutes }.toInt() } ?: 0
    var breakMinutes by remember { mutableStateOf(initialBreak) }
    var work by remember { mutableStateOf(existing?.work ?: newWork) }
    var status by remember { mutableStateOf(existing?.billingStatus ?: BillingStatus.Unbilled) }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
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
                DurationBox("Break", breakMinutes, { breakMinutes = it }, Modifier.fillMaxWidth())
                WorkSelectors(catalog, work, currency, catalogVm, onChange = { work = it }, twoColumns = false)
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    modifier = Modifier.fillMaxWidth(),
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    BillingStatus.entries.forEachIndexed { i, s ->
                        SegmentedButton(
                            selected = s == status,
                            onClick = { status = s },
                            shape = SegmentedButtonDefaults.itemShape(i, BillingStatus.entries.size, MaterialTheme.shapes.small),
                            colors = SegmentedButtonDefaults.colors(activeContainerColor = s.color(), activeContentColor = Color.Black),
                            icon = {},
                        ) { Text(if (s == BillingStatus.Unbilled) "Unbilled" else s.label, maxLines = 1) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.save(existing?.id, start.toInstant(timeZone), end?.toInstant(timeZone), note, work, status, breakMinutes, onSaved = onClose)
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
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateBox("$label date", value.date, { onChange(LocalDateTime(it, value.time)) }, Modifier.weight(1.3f))
        TimeBox("$label time", value.time, { onChange(LocalDateTime(value.date, it)) }, Modifier.weight(1f))
    }
}
