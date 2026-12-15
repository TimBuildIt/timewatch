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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.TimePickerSelectionMode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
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
        text = {
            // The dial only reads the time when it is created, so it is rebuilt after each swipe step on the numbers
            // (not after drags on the dial itself, which would cut them off).
            var swipes by remember { mutableIntStateOf(0) }
            Box(Modifier.swipeTimeHeader(state) { swipes++ }) { key(swipes) { TimePicker(state = state) } }
        },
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

/**
 * Swipe sideways on the hour or minute numbers above the clock dial to change them. Watches touches
 * before the picker does, and only takes over once a touch on the numbers moves sideways, so taps
 * still work as usual.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Modifier.swipeTimeHeader(state: TimePickerState, onStep: () -> Unit): Modifier {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    return pointerInput(state) {
        val headerHeight = with(density) { 96.dp.toPx() }
        val headerWidth = with(density) { (if (state.is24hour) 216.dp else 280.dp).toPx() }
        val hourEdge = with(density) { 108.dp.toPx() }
        val hourStep = with(density) { 24.dp.toPx() }
        val minuteStep = with(density) { 10.dp.toPx() }
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.y > headerHeight) return@awaitEachGesture
            val left = ((size.width - headerWidth) / 2).coerceAtLeast(0f)
            val onHours = down.position.x < left + hourEdge
            val startHour = state.hour
            val startMinute = state.minute
            var dragging = false
            var applied = 0
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                if (!dragging && abs(dx) > slop && abs(dx) > abs(dy)) dragging = true
                if (dragging) change.consume()
                if (!change.pressed) break
                if (dragging) {
                    val steps = (dx / if (onHours) hourStep else minuteStep).toInt()
                    if (steps != applied) {
                        applied = steps
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (onHours) state.hour = Math.floorMod(startHour + steps, 24)
                        else state.minute = Math.floorMod(startMinute + steps, 60)
                        state.selection = if (onHours) TimePickerSelectionMode.Hour else TimePickerSelectionMode.Minute
                        onStep()
                    }
                }
            }
        }
    }
}
