package com.timewatch.app.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.components.swipePages
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.Bar
import com.timewatch.app.ui.components.BarChart
import com.timewatch.app.ui.rememberNow
import com.timewatch.app.ui.theme.StatusColors
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.time.Duration
import kotlin.time.DurationUnit

private const val WEEKS_SHOWN = 12

private enum class StatPeriod(val label: String, val short: String) {
    Week("This week", "Week"), Month("This month", "Month"), Year("This year", "Year"), All("All time", "All"), Custom("Custom", "Custom"),
}

private val ALL_TIME = com.timewatch.shared.time.TimeRange(
    kotlinx.datetime.Instant.parse("1970-01-01T00:00:00Z"),
    kotlinx.datetime.Instant.parse("2200-01-01T00:00:00Z"),
)

private val NoClientColor = com.timewatch.app.ui.components.ClientPalette.NoClient

@Composable
fun StatsScreen() {
    val vm = appViewModel { EntriesViewModel(it) }
    val catalogVm = appViewModel { CatalogViewModel(it) }
    val catalog by catalogVm.catalog.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val periods = remember(settings) { vm.periods }
    val now by rememberNow()
    val today = periods.dateOf(now)
    val currency = settings.currency

    val thisWeekStart = periods.weekStart(today)
    val firstWeekStart = thisWeekStart.minus(WEEKS_SHOWN - 1, DateTimeUnit.WEEK)
    val yearStart = LocalDate(today.year, 1, 1)
    val loadFrom = periods.weekStart(minOf(firstWeekStart, yearStart))
    var period by rememberSaveable { mutableStateOf(StatPeriod.Year) }
    var customFrom by rememberSaveable(stateSaver = com.timewatch.app.ui.LocalDateSaver) { mutableStateOf(periods.monthStart(today)) }
    var customTo by rememberSaveable(stateSaver = com.timewatch.app.ui.LocalDateSaver) { mutableStateOf(today) }
    var pickRange by remember { mutableStateOf(false) }
    // Swiping a Week / Month / Year button steps that period back or forward (0 = the current one).
    var weekOffset by rememberSaveable { mutableStateOf(0) }
    var monthOffset by rememberSaveable { mutableStateOf(0) }
    var yearOffset by rememberSaveable { mutableStateOf(0) }
    val weekFrom = thisWeekStart.plus(weekOffset, DateTimeUnit.WEEK)
    val monthFrom = periods.monthStart(today).plus(monthOffset, DateTimeUnit.MONTH)
    val yearFrom = LocalDate(today.year + yearOffset, 1, 1)
    fun offsetLabel(p: StatPeriod): String? = when (p) {
        StatPeriod.Week -> if (weekOffset == 0) null else Fmt.monthDay(weekFrom)
        StatPeriod.Month -> if (monthOffset == 0) null else if (monthFrom.year == today.year) Fmt.monthShort(monthFrom) else Fmt.monthYear(monthFrom)
        StatPeriod.Year -> if (yearOffset == 0) null else yearFrom.year.toString()
        else -> null
    }
    // Swiping a bar chart pages it back in time (0 = ending now; never into the future).
    var dayPage by rememberSaveable { mutableStateOf(0) }
    var weekPage by rememberSaveable { mutableStateOf(0) }
    var yearPage by rememberSaveable { mutableStateOf(0) }
    // The days chart is one week, the current one at first (later days of it stay empty).
    val daysStart = thisWeekStart.plus(dayPage, DateTimeUnit.WEEK)
    val daysEnd = daysStart.plus(6, DateTimeUnit.DAY)
    val weeksStart = firstWeekStart.plus(weekPage * WEEKS_SHOWN, DateTimeUnit.WEEK)
    val chartYear = today.year + yearPage
    val chartsFrom = minOf(daysStart, weeksStart, LocalDate(chartYear, 1, 1))
    // All loads everything; Custom loads from the start of its first week (weekly overtime) too.
    val range = remember(today, periods, period, customFrom, customTo, weekFrom, monthFrom, yearFrom, chartsFrom) {
        when (period) {
            StatPeriod.All -> ALL_TIME
            else -> periods.dates(
                periods.weekStart(minOf(loadFrom, if (period == StatPeriod.Custom) customFrom else loadFrom, weekFrom, monthFrom, yearFrom, chartsFrom)),
                maxOf(
                    thisWeekStart.plus(1, DateTimeUnit.WEEK), LocalDate(today.year + 1, 1, 1), customTo.plus(1, DateTimeUnit.DAY),
                    weekFrom.plus(1, DateTimeUnit.WEEK), monthFrom.plus(1, DateTimeUnit.MONTH), yearFrom.plus(1, DateTimeUnit.YEAR),
                ),
            )
        }
    }
    val entries by remember(range) { vm.observe(range) }.collectAsStateWithLifecycle(emptyList())
    val sheet = remember(entries, now, catalog, periods) { vm.timesheet(entries, now, catalog) }
    // Invoice line items (parts, materials) count as income on the invoice's date, less its discount. Tax is not income.
    val container = (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.timewatch.app.TimewatchApp).container
    val invoices by remember { container.scopedInvoices() }.collectAsStateWithLifecycle(emptyList())
    // A discount only counts when the work it was taken off does: imported entries can have no rate, and so no money here.
    val unpriced = remember(entries) {
        entries.filter { it.invoiceId != null }.groupBy { it.invoiceId }
            .filterValues { l -> l.all { it.hourlyRateCents == null && (it.lockedAmountCents ?: 0L) == 0L && (it.mileageCents ?: 0L) == 0L } }.keys
    }
    fun discountOf(i: com.timewatch.shared.model.Invoice): Long = if (i.itemsCents == 0L && i.id in unpriced) 0L else i.adjustCents
    fun items(start: LocalDate, end: LocalDate, include: (com.timewatch.shared.model.Invoice) -> Boolean = { true }): Long =
        invoices.filter { it.issuedOn >= start && it.issuedOn < end && include(it) }.sumOf { it.itemsCents + discountOf(it) }

    val (from, to) = when (period) {
        StatPeriod.Week -> weekFrom to weekFrom.plus(1, DateTimeUnit.WEEK)
        StatPeriod.Month -> monthFrom to monthFrom.plus(1, DateTimeUnit.MONTH)
        StatPeriod.Year -> yearFrom to yearFrom.plus(1, DateTimeUnit.YEAR)
        StatPeriod.Custom -> customFrom to customTo.plus(1, DateTimeUnit.DAY)
        StatPeriod.All -> entries.minOfOrNull { periods.dateOf(it.start) }.let { first ->
            (first ?: today) to maxOf(today, entries.maxOfOrNull { periods.dateOf(it.start) } ?: today).plus(1, DateTimeUnit.DAY)
        }
    }
    val totals = sheet.totals(from, to)
    val inPeriod = sheet.entries(from, to)
    val mileageCents: Long = inPeriod.filter { periods.dateOf(it.start).let { d -> d >= from && d < to } }.sumOf { it.mileageCents ?: 0L }
    val itemsCents = items(from, to)
    val discountCents = invoices.filter { it.issuedOn >= from && it.issuedOn < to }.sumOf { discountOf(it) }
    val amount = (totals.amountCents ?: 0) + itemsCents
    val hours = totals.worked.toDouble(DurationUnit.HOURS)
    // Per hour of work only: mileage and line items are left out.
    val effective = if (hours > 0) (((totals.amountCents ?: 0) - mileageCents) / hours).toLong() else null
    val paid = sheet.totals(from, to) { it.billingStatus == com.timewatch.shared.model.BillingStatus.Paid }
    // Invoiced = on an invoice that isn't paid yet (with its line items).
    val awaiting = sheet.totals(from, to) { it.billingStatus == com.timewatch.shared.model.BillingStatus.Invoiced }
    val notBilled = sheet.totals(from, to) { it.billingStatus == com.timewatch.shared.model.BillingStatus.Unbilled }
    val workedDays = (generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it < to && it <= today })
        .count { sheet.worked(it, it.plus(1, DateTimeUnit.DAY)) > Duration.ZERO }

    val periodLabel = when {
        period == StatPeriod.Custom -> "${Fmt.monthDay(customFrom)} – ${Fmt.monthDay(customTo)}"
        period == StatPeriod.Week && weekOffset != 0 -> "week of ${Fmt.monthDay(weekFrom)}"
        else -> offsetLabel(period) ?: period.label.lowercase()
    }

    // Per client, largest share of hours first.
    val byClient = remember(sheet, from, to, catalog, invoices) {
        (inPeriod.map { it.work.clientId } + invoices.filter { it.itemsCents + discountOf(it) != 0L && it.issuedOn >= from && it.issuedOn < to }.map { it.clientId }).distinct().map { id ->
            val t = sheet.totals(from, to) { it.work.clientId == id }
            ClientShare(catalog.client(id)?.name ?: "No client", id, t.worked, (t.amountCents ?: 0) + items(from, to) { it.clientId == id })
        }.sortedByDescending { it.worked }.let { list ->
            val colors = com.timewatch.app.ui.components.ClientPalette.assign(list.map { it.id })
            list.map { it.copy(color = colors.getValue(it.id)) }
        }
    }
    var coloring by rememberSaveable { mutableStateOf(com.timewatch.app.ui.components.ChartColoring.Status) }
    // The bars use the rings' colors; clients only in the bars come after, largest first.
    val chartsTo = maxOf(today, daysEnd).plus(1, DateTimeUnit.DAY)
    val barColors = remember(byClient, sheet, chartsFrom, chartsTo) {
        com.timewatch.app.ui.components.ClientPalette.assign(
            byClient.map { it.id } + sheet.clientTotals(chartsFrom, chartsTo).entries.sortedByDescending { it.value.worked }.map { it.key },
        )
    }
    val barClients = mutableSetOf<String?>()

    // Bars: paid at the bottom (overtime part blue), then invoiced, then not invoiced.
    fun bar(label: String, start: LocalDate, end: LocalDate): Bar {
        val t = sheet.totals(start, end)
        val cents = (t.amountCents ?: 0) + items(start, end)
        return Bar(
            label, t.worked, amountLabel = cents.takeIf { it > 0 }?.let { shortMoney(it, currency) },
            parts = if (!coloring.byClient) com.timewatch.app.ui.components.statusParts(t) else {
                val clients = sheet.clientTotals(start, end)
                val extra = invoices.filter { it.itemsCents + discountOf(it) != 0L && it.issuedOn >= start && it.issuedOn < end }
                    .groupBy { it.clientId }.mapValues { (_, l) -> l.sumOf { it.itemsCents + discountOf(it) } }
                barClients += clients.filterValues { it.worked > Duration.ZERO }.keys
                com.timewatch.app.ui.components.chartParts(coloring, t, clients, barColors, extra)
            },
        )
    }
    val last7 = (6 downTo 0).map { back ->
        val d = daysEnd.minus(back, DateTimeUnit.DAY)
        bar(Fmt.weekday(d), d, d.plus(1, DateTimeUnit.DAY))
    }
    val weeks = (0 until WEEKS_SHOWN).map { i ->
        val start = weeksStart.plus(i, DateTimeUnit.WEEK)
        bar(Fmt.monthDay(start), start, start.plus(1, DateTimeUnit.WEEK))
    }
    val months = (1..12).map { m ->
        val first = LocalDate(chartYear, m, 1)
        bar(Fmt.monthShort(first).take(3), first, first.plus(1, DateTimeUnit.MONTH))
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Statistics", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            com.timewatch.app.ui.components.CompanyFilterChip()
        }
        // Hours and money of the four usual periods, as one compact table.
        StatsCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                listOf(
                    "This week" to (thisWeekStart to thisWeekStart.plus(1, DateTimeUnit.WEEK)),
                    "Last week" to (thisWeekStart.minus(1, DateTimeUnit.WEEK) to thisWeekStart),
                    "This month" to periods.monthStart(today).let { it to it.plus(1, DateTimeUnit.MONTH) },
                    "This year" to (yearStart to LocalDate(today.year + 1, 1, 1)),
                ).forEach { (label, r) ->
                    val t = sheet.totals(r.first, r.second)
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Num(t.worked.formatHm(), Modifier.width(80.dp))
                        Num(formatMoney((t.amountCents ?: 0) + items(r.first, r.second), currency), Modifier.width(110.dp))
                    }
                }
            }
        }

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            StatPeriod.entries.forEachIndexed { i, p ->
                fun step(n: Int) {
                    period = p
                    when (p) {
                        StatPeriod.Week -> weekOffset += n
                        StatPeriod.Month -> monthOffset += n
                        StatPeriod.Year -> yearOffset += n
                        else -> Unit
                    }
                }
                val swipeable = p == StatPeriod.Week || p == StatPeriod.Month || p == StatPeriod.Year
                SegmentedButton(
                    selected = p == period,
                    onClick = {
                        // Tapping the chosen button again goes back to the current week, month or year.
                        if (p == period) step(-when (p) { StatPeriod.Week -> weekOffset; StatPeriod.Month -> monthOffset; StatPeriod.Year -> yearOffset; else -> 0 })
                        period = p
                        if (p == StatPeriod.Custom) pickRange = true
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, StatPeriod.entries.size, MaterialTheme.shapes.small),
                    icon = {},
                    modifier = if (swipeable) Modifier.swipePages(onPrevious = { step(-1) }, onNext = { step(1) }) else Modifier,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(p.short, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        offsetLabel(p)?.let { Text(it, maxLines = 1, fontSize = 10.sp, lineHeight = 11.sp, color = MaterialTheme.colorScheme.tertiary) }
                    }
                }
            }
        }
        // Two rows: the period's totals, then the same work by billing status.
        StatsCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row {
                    Cell(
                        "Total",
                        "${totals.worked.formatHm()}\n${formatMoney(amount, currency)}" + (if (itemsCents != discountCents) "\nincl. ${formatMoney(itemsCents - discountCents, currency)} items" else "") +
                            when {
                                discountCents < 0 -> "\nless ${formatMoney(-discountCents, currency)} discount"
                                discountCents > 0 -> "\nincl. ${formatMoney(discountCents, currency)} adjustment"
                                else -> ""
                            },
                        Modifier.weight(1f),
                    )
                    Cell("Hourly", effective?.let { formatMoney(it, currency) + "/h" } ?: "—", Modifier.weight(1f))
                    Cell(
                        "Days worked",
                        "$workedDays ${if (workedDays == 1) "day" else "days"}" + if (workedDays > 0) "\n${(totals.worked / workedDays).formatHm()} avg" else "",
                        Modifier.weight(1f),
                    )
                    Cell(
                        "Overtime",
                        "${sheet.overtime(from, to).formatHm()}\n${formatMoney(sheet.overtimeCents(from, to), currency)}",
                        Modifier.weight(1f),
                        StatusColors.PaidOvertime,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row {
                    Cell("Paid", "${paid.worked.formatHm()}\n${formatMoney((paid.amountCents ?: 0) + items(from, to) { it.paid }, currency)}", Modifier.weight(1f), StatusColors.Paid)
                    Cell("Invoiced", "${awaiting.worked.formatHm()}\n${formatMoney((awaiting.amountCents ?: 0) + items(from, to) { !it.paid }, currency)}", Modifier.weight(1f), StatusColors.Invoiced)
                    Cell("Not invoiced", "${notBilled.worked.formatHm()}\n${formatMoney(notBilled.amountCents ?: 0, currency)}", Modifier.weight(1f), StatusColors.Unbilled)
                }
            }
        }

        if (byClient.isNotEmpty()) {
            StatsCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("Share by client · ${periodLabel}", style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Ring("Hours", byClient.map { it.color to it.worked.toDouble(DurationUnit.SECONDS) }, totals.worked.formatHm())
                        Ring("Dollars", byClient.map { it.color to it.cents.toDouble() }, shortMoney(amount, currency))
                    }
                    byClient.forEach { s ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(12.dp).background(s.color))
                            Text(s.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp))
                            Num("${s.worked.formatHm()} ${percent(s.worked.toDouble(DurationUnit.SECONDS), totals.worked.toDouble(DurationUnit.SECONDS))}", Modifier.width(110.dp), small = true)
                            Num("${formatMoney(s.cents, currency)} ${percent(s.cents.toDouble(), amount.toDouble())}", Modifier.width(120.dp), small = true)
                        }
                    }
                }
            }
        }

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            com.timewatch.app.ui.components.ChartColoring.entries.forEachIndexed { i, c ->
                SegmentedButton(
                    selected = c == coloring,
                    onClick = { coloring = c },
                    shape = SegmentedButtonDefaults.itemShape(i, com.timewatch.app.ui.components.ChartColoring.entries.size, MaterialTheme.shapes.small),
                    icon = {},
                ) { Text(c.label, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }
        if (coloring.byClient) {
            com.timewatch.app.ui.components.ClientLegend(
                barColors.filterKeys { it in barClients }.map { (id, color) -> (catalog.client(id)?.name ?: "No client") to color },
            )
        } else {
            StatusLegend()
        }
        ChartCard(
            if (dayPage == 0) "This week" else "${Fmt.monthDay(daysStart)} – ${Fmt.monthDay(daysEnd)}",
            last7, atPresent = dayPage == 0, onPrevious = { dayPage-- }, onNext = { if (dayPage < 0) dayPage++ }, onReset = { dayPage = 0 },
        )
        ChartCard(
            if (weekPage == 0) "Last $WEEKS_SHOWN weeks"
            else "$WEEKS_SHOWN weeks from ${Fmt.monthDay(weeksStart)}" + if (weeksStart.year != today.year) ", ${weeksStart.year}" else "",
            weeks, atPresent = weekPage == 0, onPrevious = { weekPage-- }, onNext = { if (weekPage < 0) weekPage++ }, onReset = { weekPage = 0 },
        )
        ChartCard(
            "$chartYear by month",
            months, atPresent = yearPage == 0, onPrevious = { yearPage-- }, onNext = { if (yearPage < 0) yearPage++ }, onReset = { yearPage = 0 },
        )
    }
    if (pickRange) {
        com.timewatch.app.ui.components.DateRangeDialog(
            initialFrom = customFrom,
            initialTo = customTo,
            onPick = { a, b -> customFrom = a; customTo = b },
            onDismiss = { pickRange = false },
        )
    }
}

private data class ClientShare(val name: String, val id: String?, val worked: Duration, val cents: Long, val color: Color = NoClientColor)

private fun percent(part: Double, whole: Double) = if (whole <= 0) "" else "${kotlin.math.round(part / whole * 100).toInt()}%"

@Composable
private fun Num(text: String, modifier: Modifier, small: Boolean = false) {
    Text(
        text,
        style = (if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium).copy(fontFeatureSettings = "tnum"),
        fontWeight = if (small) null else FontWeight.SemiBold,
        textAlign = TextAlign.End,
        maxLines = 1,
        modifier = modifier,
    )
}

/** A small label over a value; [accent] colors the label. */
@Composable
private fun Cell(label: String, value: String, modifier: Modifier, accent: Color? = null) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = accent ?: MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (accent != null) FontWeight.Bold else null)
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
    }
}

/** A ring split by the shares given (color to value), titled, with [center] in the middle. */
@Composable
private fun Ring(title: String, parts: List<Pair<Color, Double>>, center: String) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.size(140.dp).padding(top = 6.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = this.size.minDimension * 0.16f
                val topLeft = Offset(stroke / 2, stroke / 2)
                val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
                val total = parts.sumOf { it.second }
                if (total <= 0) {
                    drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                    return@Canvas
                }
                var startAngle = -90f
                parts.forEach { (color, v) ->
                    val sweep = (v / total * 360).toFloat()
                    if (sweep > 0f) drawArc(color, startAngle, sweep, false, topLeft, arcSize, style = Stroke(stroke))
                    startAngle += sweep
                }
            }
            Text(center, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Whole dollars, or "\$1.2k" from a thousand up, short enough for a bar label. */
private fun shortMoney(cents: Long, currency: String): String {
    val dollars = (cents + 50) / 100
    if (dollars < 1000) return formatMoney(dollars * 100, currency).removeSuffix(".00")
    val symbol = formatMoney(0, currency).substringBefore("0")
    val k = dollars / 100 / 10.0
    return symbol + (if (k >= 100) k.toLong().toString() else "%.1f".format(k).removeSuffix(".0")) + "k"
}

@Composable
private fun ChartCard(
    title: String,
    bars: List<Bar>,
    atPresent: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onReset: () -> Unit,
) {
    // Swipe right for earlier, left for later (up to now); "Now" jumps back to the present.
    StatsCard(Modifier.fillMaxWidth().swipePages(onPrevious = onPrevious, onNext = onNext)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (atPresent) {
                    Text("‹ swipe for earlier", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(
                        "Now ›",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(onClick = onReset).padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
            BarChart(bars, chartHeight = 120)
        }
    }
}

@Composable
private fun StatusLegend() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(
            StatusColors.Paid to "Paid",
            StatusColors.PaidOvertime to "Paid overtime",
            StatusColors.Invoiced to "Invoiced",
            StatusColors.Unbilled to "Not invoiced",
        ).forEach { (color, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).background(color))
                Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

/**
 * The boxes on this page: outlined and square on the page's own background, like the chips and buttons
 * elsewhere, rather than a lighter filled card.
 */
@Composable
private fun StatsCard(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    androidx.compose.material3.OutlinedCard(
        modifier,
        shape = androidx.compose.ui.graphics.RectangleShape,
        colors = androidx.compose.material3.CardDefaults.outlinedCardColors(containerColor = Color.Transparent),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        content = content,
    )
}
