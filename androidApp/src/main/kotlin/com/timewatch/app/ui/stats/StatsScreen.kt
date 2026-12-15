package com.timewatch.app.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.Bar
import com.timewatch.app.ui.components.BarChart
import com.timewatch.app.ui.components.StatTile
import com.timewatch.app.ui.rememberNow
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.shared.time.TimeRange
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.time.Duration

private const val WEEKS_SHOWN = 12

@Composable
fun StatsScreen() {
    val vm = appViewModel { EntriesViewModel(it) }
    val catalogVm = appViewModel { CatalogViewModel(it) }
    val catalog by catalogVm.catalog.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val periods = remember(settings) { vm.periods }
    val now by rememberNow()
    val today = periods.dateOf(now)

    val thisWeekStart = periods.weekStart(today)
    val firstWeekStart = thisWeekStart.minus(WEEKS_SHOWN - 1, DateTimeUnit.WEEK)
    val yearStart = LocalDate(today.year, 1, 1)
    val range = remember(today, periods) {
        val from = minOf(firstWeekStart, yearStart)
        periods.dates(from, maxOf(thisWeekStart.plus(1, DateTimeUnit.WEEK), LocalDate(today.year + 1, 1, 1)))
    }
    val entries by remember(range) { vm.observe(range) }.collectAsStateWithLifecycle(emptyList())

    val sheet = remember(entries, now, catalog, periods) { vm.timesheet(entries, now, catalog) }

    // Every range here is made of whole working days.
    fun total(r: TimeRange) = sheet.worked(periods.dateOf(r.start), periods.dateOf(r.end))

    val monthRange = periods.month(today)
    val monthDays = generateSequence(periods.monthStart(today)) { it.plus(1, DateTimeUnit.DAY) }
        .takeWhile { it <= today }
        .map { total(periods.day(it)) }
        .toList()
    val workedDays = monthDays.count { it > Duration.ZERO }
    val average = if (workedDays == 0) Duration.ZERO else monthDays.fold(Duration.ZERO, Duration::plus) / workedDays

    val last7 = (6 downTo 0).map { back ->
        val d = today.minus(back, DateTimeUnit.DAY)
        Bar(Fmt.weekday(d), total(periods.day(d)))
    }
    val weeks = (0 until WEEKS_SHOWN).map { i ->
        val start = firstWeekStart.plus(i, DateTimeUnit.WEEK)
        Bar(Fmt.monthDay(start), total(periods.week(start)))
    }
    val months = (1..12).map { m ->
        val first = LocalDate(today.year, m, 1)
        Bar(Fmt.monthShort(first).take(3), total(periods.month(first)))
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Statistics", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("This week", total(periods.week(today)), Modifier.weight(1f))
            StatTile("Last week", total(periods.week(today.minus(1, DateTimeUnit.WEEK))), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("This month", total(monthRange), Modifier.weight(1f))
            StatTile("This year", total(periods.year(today)), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Days worked (month)", workedDays.toString(), Modifier.weight(1f))
            StatTile("Avg per day worked", average.formatHm(), Modifier.weight(1f))
        }
        ChartCard("Last 7 days", last7)
        ChartCard("Last $WEEKS_SHOWN weeks", weeks)
        ChartCard("${today.year} by month", months)
    }
}

@Composable
private fun ChartCard(title: String, bars: List<Bar>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 8.dp))
            BarChart(bars)
        }
    }
}
