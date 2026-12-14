package com.timewatch.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.timewatch.app.ui.EntryItem
import com.timewatch.app.ui.Fmt
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

@Composable
fun EntryRow(
    item: EntryItem,
    timeZone: TimeZone,
    catalog: Catalog,
    currency: String,
    showDate: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val entry = item.entry
    val startDate = entry.start.toLocalDateTime(timeZone).date
    val endText = entry.end?.let { end ->
        val endDate = end.toLocalDateTime(timeZone).date
        if (endDate == startDate) Fmt.time(end, timeZone) else "${Fmt.dayShort(endDate)} ${Fmt.time(end, timeZone)}"
    } ?: "now"
    val work = catalog.describe(entry.work)
    val details = buildList {
        if (item.breaks > Duration.ZERO) add("Break ${item.breaks.formatHm()}")
        if (entry.note.isNotBlank()) add(entry.note)
    }.joinToString(" · ")
    val amount = entry.hourlyRateCents?.let { formatMoney(com.timewatch.shared.model.amountFor(item.worked, it), currency) }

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
        overlineContent = if (showDate) ({ Text(Fmt.dayShort(startDate)) }) else null,
        headlineContent = { Text("${Fmt.time(entry.start, timeZone)} – $endText") },
        supportingContent = if (work.isNotEmpty() || details.isNotEmpty()) ({
            Column {
                if (work.isNotEmpty()) Text(work, maxLines = 1, color = MaterialTheme.colorScheme.primary)
                if (details.isNotEmpty()) Text(details, maxLines = 2)
            }
        }) else null,
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(item.worked.formatHm(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (amount != null) Text(amount, style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}
