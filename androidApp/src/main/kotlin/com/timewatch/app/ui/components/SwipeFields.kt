package com.timewatch.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.Fmt
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

/**
 * Swipe sideways to change a value: every [step] of horizontal movement applies one step of
 * [adjust] (right = forward). Steps count from the value at the start of the drag, so fast swipes
 * never lose steps.
 */
@Composable
fun <T> Modifier.swipeAdjust(value: T, step: Dp, adjust: (T, Int) -> T, onChange: (T) -> Unit): Modifier {
    val stepPx = with(LocalDensity.current) { step.toPx() }
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    return pointerInput(stepPx) {
        var start = current
        var dragged = 0f
        var applied = 0
        detectHorizontalDragGestures(onDragStart = { start = current; dragged = 0f; applied = 0 }) { pointer, dx ->
            pointer.consume()
            dragged += dx
            val steps = (dragged / stepPx).toInt()
            if (steps != applied) {
                applied = steps
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                change(adjust(start, steps))
            }
        }
    }
}

/** Squared outlined box with a small label above it, matching the other fields. */
@Composable
internal fun LabeledBox(label: String, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), RectangleShape),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

@Composable
private fun StepArrow(forward: Boolean, onClick: () -> Unit) {
    Box(Modifier.width(32.dp).fillMaxHeight().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(
            if (forward) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = if (forward) "Next" else "Previous",
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** A date: swipe sideways or tap the arrows to change by a day, tap the date for a calendar. */
@Composable
fun DateBox(label: String, value: LocalDate, onChange: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    var pick by remember { mutableStateOf(false) }
    val shift = { d: LocalDate, n: Int -> d.plus(n, DateTimeUnit.DAY) }
    LabeledBox(label, modifier) {
        Row(Modifier.fillMaxWidth().swipeAdjust(value, 28.dp, shift, onChange), verticalAlignment = Alignment.CenterVertically) {
            StepArrow(false) { onChange(shift(value, -1)) }
            Text(
                Fmt.dayShort(value),
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f).clickable { pick = true }.padding(vertical = 14.dp),
            )
            StepArrow(true) { onChange(shift(value, 1)) }
        }
    }
    if (pick) DatePickerDialogFor(value, onPick = onChange, onDismiss = { pick = false })
}

private fun LocalTime.plusMinutes(n: Int): LocalTime {
    val total = Math.floorMod(hour * 60 + minute + n, 24 * 60)
    return LocalTime(total / 60, total % 60)
}

/**
 * A time of day: swipe sideways on the hours or the minutes to change them, tap for a clock.
 * Wraps around midnight without changing any date.
 */
@Composable
fun TimeBox(label: String, value: LocalTime, onChange: (LocalTime) -> Unit, modifier: Modifier = Modifier) {
    var pick by remember { mutableStateOf(false) }
    val h24 = Fmt.hour24
    val hourText = if (h24) value.hour.toString().padStart(2, '0') else ((value.hour + 11) % 12 + 1).toString()
    val minuteText = value.minute.toString().padStart(2, '0')
    LabeledBox(label, modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Text(
                hourText,
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .swipeAdjust(value, 24.dp, { t, n -> t.plusMinutes(60 * n) }, onChange)
                    .clickable { pick = true }
                    .padding(vertical = 14.dp),
            )
            Text(":", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 2.dp))
            Text(
                minuteText,
                textAlign = TextAlign.Start,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .swipeAdjust(value, 12.dp, { t, n -> t.plusMinutes(n) }, onChange)
                    .clickable { pick = true }
                    .padding(vertical = 14.dp),
            )
            if (!h24) {
                Text(
                    if (value.hour < 12) "AM" else "PM",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { onChange(value.plusMinutes(12 * 60)) }.padding(horizontal = 8.dp, vertical = 14.dp),
                )
            }
        }
    }
    if (pick) TimePickerDialogFor(label, value, onPick = onChange, onDismiss = { pick = false })
}

/**
 * A length of time in hours and minutes (e.g. a break): swipe sideways on the hours or minutes to change
 * them, tap to type them in. Never goes below zero.
 */
@Composable
fun DurationBox(label: String, minutes: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    var edit by remember { mutableStateOf(false) }
    val clamp = { m: Int -> m.coerceIn(0, 24 * 60) }
    LabeledBox(label, modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StepArrow(false) { onChange(clamp(minutes - 5)) }
            Text(
                "${minutes / 60} h",
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .swipeAdjust(minutes, 24.dp, { m, n -> clamp(m + 60 * n) }, onChange)
                    .clickable { edit = true }
                    .padding(vertical = 14.dp),
            )
            Text(
                " ${(minutes % 60).toString().padStart(2, '0')} m",
                textAlign = TextAlign.Start,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .swipeAdjust(minutes, 12.dp, { m, n -> clamp(m + n) }, onChange)
                    .clickable { edit = true }
                    .padding(vertical = 14.dp),
            )
            StepArrow(true) { onChange(clamp(minutes + 5)) }
        }
    }
    if (edit) {
        var h by remember { mutableStateOf((minutes / 60).toString()) }
        var m by remember { mutableStateOf((minutes % 60).toString()) }
        val total = (h.trim().ifEmpty { "0" }.toIntOrNull() ?: -1).let { hh ->
            (m.trim().ifEmpty { "0" }.toIntOrNull() ?: -1).let { mm -> if (hh < 0 || mm !in 0..59) null else hh * 60 + mm }
        }
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text(label) },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(h, { h = it }, label = { Text("Hours") }, singleLine = true, isError = total == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(m, { m = it }, label = { Text("Minutes") }, singleLine = true, isError = total == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
            },
            confirmButton = {
                TextButton(enabled = total != null, onClick = { total?.let { onChange(clamp(it)) }; edit = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { edit = false }) { Text("Cancel") } },
        )
    }
}
