package com.timewatch.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.EntryItem
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.theme.StatusColors
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.time.formatHoursMinutes
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

fun BillingStatus.color(): Color = when (this) {
    BillingStatus.Unbilled -> StatusColors.Unbilled
    BillingStatus.Invoiced -> StatusColors.Invoiced
    BillingStatus.Paid -> StatusColors.Paid
}

/**
 * One record:
 * ```
 * ▌ 07:05 – 19:45           ☕ 1h 03m   12h 33m
 * ▌ Client   Project · Task    $25/h    $123
 * ▌ note
 * ```
 * The bar on the left shows billing status: red not invoiced, yellow invoiced, green paid.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EntryRow(
    item: EntryItem,
    timeZone: TimeZone,
    catalog: Catalog,
    currency: String,
    showDate: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    /** Instead of [onClick]: gets whether the tap was on the right half of the row. */
    onClickSide: ((rightHalf: Boolean) -> Unit)? = null,
) {
    val entry = item.entry
    var downX by remember { mutableFloatStateOf(0f) }
    var rowWidth by remember { mutableIntStateOf(1) }
    val startDate = entry.start.toLocalDateTime(timeZone).date
    val endText = entry.end?.let { end ->
        val endDate = end.toLocalDateTime(timeZone).date
        if (endDate == startDate) Fmt.time(end, timeZone) else "${Fmt.time(end, timeZone)} (${endDate.dayOfMonth})"
    } ?: if (entry.isPaused) "on break" else "now"
    val times = buildString {
        if (showDate) append("${Fmt.dayShort(startDate)}  ")
        append("${Fmt.time(entry.start, timeZone)} – $endText")
    }
    val client = catalog.client(entry.work.clientId)?.name
    val project = listOfNotNull(catalog.project(entry.work.projectId)?.name, catalog.task(entry.work.taskId)?.name).joinToString(" · ")
    val note = entry.note.trim()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)) else Modifier)
            .then(
                if (onClick != null || onLongClick != null || onClickSide != null) Modifier
                    .onSizeChanged { rowWidth = it.width }
                    // Notes where a touch starts (without taking it) so a tap knows which half it hit.
                    .pointerInput(Unit) { awaitEachGesture { downX = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position.x } }
                    .combinedClickable(
                        onClick = { if (onClickSide != null) onClickSide(downX > rowWidth / 2f) else onClick?.invoke() },
                        onLongClick = onLongClick,
                    )
                else Modifier,
            ),
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(entry.billingStatus.color()))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    times,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (entry.isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (item.breaks > Duration.ZERO) {
                    Icon(
                        Icons.Filled.Coffee,
                        contentDescription = "Break",
                        tint = muted.copy(alpha = 0.8f),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        item.breaks.formatHoursMinutes(),
                        style = MaterialTheme.typography.bodySmall,
                        color = muted.copy(alpha = 0.8f),
                        modifier = Modifier.padding(start = 2.dp, end = 12.dp),
                    )
                }
                Text(item.worked.formatHoursMinutes(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (client != null || project.isNotEmpty() || item.amountCents != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f)) {
                        if (client != null) {
                            Text(client, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Box(Modifier.width(16.dp))
                        }
                        Text(project, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // Rate per hour sits under the break time, left of the amount.
                    entry.hourlyRateCents?.let {
                        Text(
                            "${formatMoney(it, currency)}/h",
                            style = MaterialTheme.typography.bodySmall,
                            color = muted.copy(alpha = 0.8f),
                            maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp, end = 12.dp),
                        )
                    }
                    item.amountCents?.let { Text(formatMoney(it, currency), fontWeight = FontWeight.SemiBold) }
                }
            }
            if (note.isNotEmpty()) {
                Text(note, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
