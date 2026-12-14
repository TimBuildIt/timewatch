package com.timewatch.app.ui.records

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timewatch.app.ui.Fmt
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlin.time.Duration

enum class CalendarMode(val label: String) { Week("Week"), Month("Month"), Year("Year") }

/** What a calendar needs to draw each day. */
class CalendarDays(
    val periods: Periods,
    val today: LocalDate,
    val totals: Map<LocalDate, Duration>,
    val selection: ClosedRange<LocalDate>?,
    val onTap: (LocalDate) -> Unit,
) {
    fun worked(d: LocalDate) = totals[d] ?: Duration.ZERO
    fun selected(d: LocalDate) = selection?.contains(d) == true
}

@Composable
fun WeekdayHeader(days: CalendarDays, small: Boolean = false) {
    val start = days.periods.weekStart(days.today)
    Row(Modifier.fillMaxWidth()) {
        (0 until 7).forEach { i ->
            val label = Fmt.weekday(start.plus(i, DateTimeUnit.DAY))
            Text(
                if (small) label.take(1) else label,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = if (small) 9.sp else 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun WeekCalendar(weekStart: LocalDate, days: CalendarDays) {
    Column(Modifier.padding(horizontal = 8.dp)) {
        WeekdayHeader(days)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (0 until 7).forEach { i ->
                val date = weekStart.plus(i, DateTimeUnit.DAY)
                Box(Modifier.weight(1f).aspectRatio(0.55f)) {
                    DayCell(date, days, showMonth = date.dayOfMonth == 1 || i == 0)
                }
            }
        }
    }
}

@Composable
fun MonthCalendar(month: LocalDate, days: CalendarDays) {
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        WeekdayHeader(days)
        monthCells(month, days.periods).chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { date ->
                    Box(Modifier.weight(1f).aspectRatio(0.9f)) {
                        if (date != null) DayCell(date, days)
                    }
                }
            }
        }
    }
}

@Composable
fun YearCalendar(year: Int, days: CalendarDays, onMonthClick: (LocalDate) -> Unit) {
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        (1..12).chunked(3).forEach { months ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                months.forEach { m ->
                    val first = LocalDate(year, m, 1)
                    Column(Modifier.weight(1f)) {
                        Text(
                            Fmt.monthShort(first),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().clickable { onMonthClick(first) }.padding(vertical = 2.dp),
                        )
                        WeekdayHeader(days, small = true)
                        monthCells(first, days.periods).chunked(7).forEach { week ->
                            Row(horizontalArrangement = Arrangement.spacedBy(1.dp), modifier = Modifier.padding(bottom = 1.dp)) {
                                week.forEach { date ->
                                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                                        if (date != null) MiniDayCell(date, days)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Dates of [month] padded with leading nulls so the first day lands under its weekday. */
private fun monthCells(month: LocalDate, periods: Periods): List<LocalDate?> {
    val first = LocalDate(month.year, month.month, 1)
    val leading = (first.dayOfWeek.isoDayNumber - periods.firstDayOfWeek.isoDayNumber + 7) % 7
    val dates = generateSequence(first) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it.month == first.month }.toList()
    val cells = List(leading) { null } + dates
    return cells + List((7 - cells.size % 7) % 7) { null }
}

private data class CellColors(val background: androidx.compose.ui.graphics.Color, val content: androidx.compose.ui.graphics.Color)

@Composable
private fun colorsFor(date: LocalDate, days: CalendarDays): CellColors {
    val c = MaterialTheme.colorScheme
    return when {
        days.selected(date) -> CellColors(c.primary, c.onPrimary)
        days.worked(date) > Duration.ZERO -> CellColors(c.secondaryContainer, c.onSecondaryContainer)
        else -> CellColors(c.surfaceVariant.copy(alpha = 0.5f), c.onSurface)
    }
}

@Composable
private fun DayCell(date: LocalDate, days: CalendarDays, showMonth: Boolean = false) {
    val colors = colorsFor(date, days)
    val worked = days.worked(date)
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background, RectangleShape)
            .then(todayBorder(date, days))
            .clickable { days.onTap(date) }
            .padding(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showMonth) Text(Fmt.monthShort(date), color = colors.content, fontSize = 10.sp)
        Text(date.dayOfMonth.toString(), color = colors.content, style = MaterialTheme.typography.bodyMedium)
        if (worked > Duration.ZERO) {
            Text(worked.formatHm(), color = colors.content, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun MiniDayCell(date: LocalDate, days: CalendarDays) {
    val colors = colorsFor(date, days)
    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background, RectangleShape)
            .then(todayBorder(date, days, 1.dp))
            .clickable { days.onTap(date) },
        contentAlignment = Alignment.Center,
    ) {
        Text(date.dayOfMonth.toString(), color = colors.content, fontSize = 7.sp, lineHeight = 7.sp)
    }
}

@Composable
private fun todayBorder(date: LocalDate, days: CalendarDays, width: androidx.compose.ui.unit.Dp = 2.dp): Modifier =
    if (date == days.today) {
        val color = if (days.selected(date)) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.tertiary
        Modifier.border(BorderStroke(width, color), RectangleShape)
    } else Modifier
