package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime

// Material date pickers work in UTC-midnight millis; these helpers convert to/from LocalDate.
fun LocalDate.toPickerMillis(): Long = atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
fun Long.pickerMillisToDate(): LocalDate = Instant.fromEpochMilliseconds(this).toLocalDateTime(TimeZone.UTC).date

@Composable
fun DatePickerDialogFor(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.toPickerMillis())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(it.pickerMillisToDate()) }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state = state)
    }
}

@Composable
fun TimePickerDialogFor(title: String, initial: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = com.timewatch.app.ui.Fmt.hour24,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = {
                onPick(LocalTime(state.hour, state.minute))
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Pick a date range: Start and End boxes (swipe or tap) above a range calendar. The calendar's own
 * header is hidden so the dates are shown once.
 */
@Composable
fun DateRangeDialog(
    initialFrom: LocalDate,
    initialTo: LocalDate,
    onPick: (LocalDate, LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initialFrom.toPickerMillis(),
        initialSelectedEndDateMillis = initialTo.toPickerMillis(),
    )
    val from = state.selectedStartDateMillis?.pickerMillisToDate()
    val to = state.selectedEndDateMillis?.pickerMillisToDate()
    fun select(start: LocalDate, end: LocalDate, show: LocalDate) {
        state.setSelection(start.toPickerMillis(), end.toPickerMillis())
        state.displayedMonthMillis = LocalDate(show.year, show.month, 1).toPickerMillis()
    }
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = from != null,
                onClick = {
                    if (from != null) onPick(from, to ?: from)
                    onDismiss()
                },
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        // The dialog stacks its content, so lay out the boxes and calendar in our own column.
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DateBox("Start", from ?: initialFrom, onChange = { d ->
                    select(d, to?.takeIf { it >= d } ?: d, d)
                }, Modifier.weight(1f))
                DateBox("End", to ?: from ?: initialTo, onChange = { d ->
                    select(from?.takeIf { it <= d } ?: d, d, d)
                }, Modifier.weight(1f))
            }
            DateRangePicker(state = state, title = null, headline = null, showModeToggle = false, modifier = Modifier.weight(1f))
        }
    }
}
