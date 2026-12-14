package com.timewatch.app.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.EntryItem
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.LocalDateSaver
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.EditTarget
import com.timewatch.app.ui.components.EntryEditor
import com.timewatch.app.ui.components.EntryRow
import com.timewatch.app.ui.components.MonthSwitcher
import com.timewatch.app.ui.rememberNow
import com.timewatch.shared.model.totalWorked
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlin.time.Duration

@Composable
fun CalendarScreen() {
    val vm = appViewModel { EntriesViewModel(it) }
    val periods = remember { vm.periods }
    val now by rememberNow()
    val today = periods.dateOf(now)
    var month by rememberSaveable(stateSaver = LocalDateSaver) {
        mutableStateOf(periods.monthStart(periods.dateOf(Clock.System.now())))
    }
    var selected by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf(periods.dateOf(Clock.System.now())) }
    var editing by remember { mutableStateOf<EditTarget?>(null) }

    val range = remember(month) { periods.month(month) }
    val entries by remember(range) { vm.observe(range) }.collectAsStateWithLifecycle(emptyList())
    val days = remember(month) {
        generateSequence(month) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it.month == month.month }.toList()
    }
    val totals = remember(entries, now) { days.associateWith { entries.totalWorked(periods.day(it), now) } }
    val selectedRange = periods.day(selected)
    val selectedEntries = entries.filter { it.span(now).intersect(selectedRange) != null }.sortedBy { it.start }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            MonthSwitcher(month) {
                month = it
                selected = if (it.month == today.month && it.year == today.year) today else it
            }
        }
        item {
            val weekStart = periods.weekStart(today)
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                (0 until 7).forEach { offset ->
                    Text(
                        Fmt.weekday(weekStart.plus(offset, DateTimeUnit.DAY)),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            val leading = (month.dayOfWeek.isoDayNumber - periods.firstDayOfWeek.isoDayNumber + 7) % 7
            val cells: List<LocalDate?> = List(leading) { null } + days
            Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                cells.chunked(7).forEach { week ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        week.forEach { date ->
                            Box(Modifier.weight(1f).aspectRatio(0.9f)) {
                                if (date != null) {
                                    DayCell(date, totals[date] ?: Duration.ZERO, date == selected, date == today) { selected = date }
                                }
                            }
                        }
                        repeat(7 - week.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Fmt.dayLong(selected), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    (totals[selected] ?: Duration.ZERO).formatHm(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (selectedEntries.isEmpty()) {
            item {
                Text(
                    "No entries on this day.",
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(selectedEntries, key = { it.id }) { entry ->
            EntryRow(EntryItem.of(entry, now), periods.timeZone, onClick = { editing = EditTarget.Existing(entry) })
        }
    }

    editing?.let { EntryEditor(it, vm, periods.timeZone, onClose = { editing = null }) }
}

@Composable
private fun DayCell(date: LocalDate, worked: Duration, selected: Boolean, isToday: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    val background = when {
        selected -> colors.primary
        worked > Duration.ZERO -> colors.primaryContainer
        else -> colors.surfaceVariant.copy(alpha = 0.4f)
    }
    val content = if (selected) colors.onPrimary else colors.onSurface
    Column(
        Modifier
            .fillMaxSize()
            .background(background, shape)
            .then(if (isToday && !selected) Modifier.border(BorderStroke(2.dp, colors.primary), shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(date.dayOfMonth.toString(), color = content, style = MaterialTheme.typography.bodyMedium)
        if (worked > Duration.ZERO) {
            Text(worked.formatHm(), color = content, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
