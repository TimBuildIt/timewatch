package com.timewatch.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.timewatch.app.ui.EntryItem
import com.timewatch.app.ui.Fmt
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

@Composable
fun EntryRow(item: EntryItem, timeZone: TimeZone, onClick: (() -> Unit)? = null) {
    val entry = item.entry
    val startDate = entry.start.toLocalDateTime(timeZone).date
    val endText = entry.end?.let { end ->
        val endDate = end.toLocalDateTime(timeZone).date
        if (endDate == startDate) Fmt.time(end, timeZone) else "${Fmt.dayShort(endDate)} ${Fmt.time(end, timeZone)}"
    } ?: "now"
    val details = buildList {
        if (item.breaks > Duration.ZERO) add("Break ${item.breaks.formatHm()}")
        if (entry.note.isNotBlank()) add(entry.note)
    }.joinToString(" · ")

    ListItem(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        leadingContent = {
            val icon = when {
                entry.isPaused -> Icons.Filled.Pause
                entry.isRunning -> Icons.Filled.PlayArrow
                else -> Icons.Filled.Schedule
            }
            Icon(icon, contentDescription = null, tint = if (entry.isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        },
        headlineContent = { Text("${Fmt.time(entry.start, timeZone)} – $endText") },
        supportingContent = if (details.isNotEmpty()) ({ Text(details, maxLines = 2) }) else null,
        trailingContent = {
            Text(item.worked.formatHm(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        },
    )
}
