package com.timewatch.app.ui.records

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import com.timewatch.app.ui.components.ChartColoring
import com.timewatch.app.ui.components.chartParts
import com.timewatch.shared.pay.ClientTotals
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.theme.StatusColors
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.pay.DayTotals
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.minus
import kotlin.time.Duration
import kotlin.time.DurationUnit

enum class CalendarMode(val label: String) { Week("Week"), Month("Month"), Year("Year") }

/** What a calendar needs to draw each day. */
class CalendarDays(
    val periods: Periods,
    val today: LocalDate,
    val totals: Map<LocalDate, DayTotals>,
    val selection: ClosedRange<LocalDate>?,
    val currency: String,
    val onTap: (LocalDate) -> Unit,
    val coloring: ChartColoring = ChartColoring.Status,
    val clientDays: Map<LocalDate, Map<String?, ClientTotals>> = emptyMap(),
    val clientColors: Map<String?, Color> = emptyMap(),
    /** Phone calendar events by the days they cover. */
    val events: Map<LocalDate, List<com.timewatch.app.PhoneEvent>> = emptyMap(),
) {
    fun of(d: LocalDate): DayTotals? = totals[d]?.takeIf { it.worked > Duration.ZERO }

    /** The day's fill, bottom to top: by billing status, or by client. */
    fun parts(d: LocalDate): List<Pair<Color, Duration>> =
        of(d)?.let { chartParts(coloring, it, clientDays[d].orEmpty(), clientColors) }.orEmpty()
    fun selected(d: LocalDate) = selection?.contains(d) == true
    fun eventsOn(d: LocalDate): List<com.timewatch.app.PhoneEvent> = events[d].orEmpty()

    /**
     * Each week, every event gets a row ("lane") of its own that it keeps on every day it covers, so a
     * multi-day event's bar lines up into one continuous bar. Longer events take the top rows.
     */
    private val lanes: Pair<Map<Pair<String, LocalDate>, Int>, Map<LocalDate, Int>> by lazy {
        val lane = HashMap<Pair<String, LocalDate>, Int>()
        val count = HashMap<LocalDate, Int>()
        events.entries.groupBy { periods.weekStart(it.key) }.forEach { (week, dayEntries) ->
            val byEvent = LinkedHashMap<String, MutableList<LocalDate>>()
            val event = HashMap<String, com.timewatch.app.PhoneEvent>()
            dayEntries.forEach { (d, list) -> list.forEach { e -> byEvent.getOrPut(e.key) { mutableListOf() }.add(d); event[e.key] = e } }
            val taken = HashMap<LocalDate, MutableSet<Int>>()
            byEvent.entries
                .sortedWith(compareBy({ it.value.min() }, { -it.value.size }, { !event.getValue(it.key).allDay }, { event.getValue(it.key).begin }))
                .forEach { (key, dates) ->
                    var l = 0
                    while (dates.any { taken[it]?.contains(l) == true }) l++
                    dates.forEach { taken.getOrPut(it) { mutableSetOf() }.add(l) }
                    lane[key to week] = l
                    count[week] = maxOf(count[week] ?: 0, l + 1)
                }
        }
        lane to count
    }
    fun laneOf(e: com.timewatch.app.PhoneEvent, d: LocalDate): Int = lanes.first[e.key to periods.weekStart(d)] ?: 0
    fun lanesInWeek(d: LocalDate): Int = lanes.second[periods.weekStart(d)] ?: 0
}

/** Colors shared by every calendar view. */
private class CalendarColors(val empty: Color, val text: Color, val selected: Color, val today: Color, val selectedInner: Color? = null)

@Composable
private fun calendarColors(): CalendarColors {
    val c = MaterialTheme.colorScheme
    // Christmas: the selected days get a red box.
    val selected = if (com.timewatch.app.ui.theme.LocalHoliday.current == com.timewatch.app.ui.theme.Holiday.Christmas) Color(0xFFE53935) else c.onSurface
    // A thin white line inside the red box keeps it visible on red (not invoiced) days.
    return CalendarColors(c.surfaceVariant.copy(alpha = 0.5f), c.onSurface, selected, c.tertiary, if (selected != c.onSurface) Color.White else null)
}

/**
 * Fills a day like the statistics bars, from the bottom, each part by its share of the day:
 * by status paid (green, its overtime blue), invoiced (yellow), not invoiced (red); or by client.
 */
private fun DrawScope.drawDayFill(topLeft: Offset, size: Size, parts: List<Pair<Color, Duration>>, empty: Color) {
    val total = parts.sumOf { it.second.toDouble(DurationUnit.SECONDS) }.takeIf { it > 0 } ?: return drawRect(empty, topLeft, size)
    var bottom = topLeft.y + size.height
    parts.forEach { (color, part) ->
        val h = (part.toDouble(DurationUnit.SECONDS) / total * size.height).toFloat()
        if (h > 0f) {
            drawRect(color, Offset(topLeft.x, bottom - h), Size(size.width, h))
            bottom -= h
        }
    }
}

private fun DrawScope.drawMarks(topLeft: Offset, size: Size, date: LocalDate, days: CalendarDays, colors: CalendarColors, width: Float) {
    if (days.selected(date)) {
        drawRect(colors.selected, topLeft + Offset(width / 2, width / 2), Size(size.width - width, size.height - width), style = Stroke(width))
        colors.selectedInner?.let { inner ->
            val w = width / 2
            drawRect(inner, topLeft + Offset(width + w / 2, width + w / 2), Size(size.width - 2 * width - w, size.height - 2 * width - w), style = Stroke(w))
        }
    } else if (date == days.today) {
        drawRect(colors.today, topLeft + Offset(width / 2, width / 2), Size(size.width - width, size.height - width), style = Stroke(width))
    }
}

/** Status colors are bright, so text on them is black; client colors can be dark, so white with a shadow. Empty cells use the theme's text color. */
private fun textColor(day: DayTotals?, colors: CalendarColors, days: CalendarDays) =
    if (day == null) colors.text else if (days.coloring.byClient) Color.White else Color.Black

private fun textShadow(day: DayTotals?, days: CalendarDays) =
    if (day != null && days.coloring.byClient) Shadow(Color.Black, Offset(0f, 1f), 3f) else null

private fun Modifier.dayBackground(date: LocalDate, days: CalendarDays, colors: CalendarColors) = drawBehind {
    drawDayFill(Offset.Zero, size, days.parts(date), colors.empty)
    drawMarks(Offset.Zero, size, date, days, colors, 2.dp.toPx())
}

/** Whole dollars, short enough for a calendar cell. */
private fun shortMoney(cents: Long, currency: String) = formatMoney((cents + 50) / 100 * 100, currency).removeSuffix(".00")

@Composable
fun WeekdayHeader(days: CalendarDays, small: Boolean = false, leading: androidx.compose.ui.unit.Dp = 0.dp) {
    val start = days.periods.weekStart(days.today)
    Row(Modifier.fillMaxWidth()) {
        if (leading > 0.dp) Text(
            "Wk",
            modifier = Modifier.width(leading),
            textAlign = TextAlign.Center,
            fontSize = if (small) 9.sp else 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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

private val WEEK_COLUMN = 46.dp

/**
 * The month view: always six weeks, so every month is the same height. Days of the months either side are
 * shown faded. Each week starts with its number and its totals.
 */
@Composable
fun MonthCalendar(month: LocalDate, days: CalendarDays) {
    val first = LocalDate(month.year, month.month, 1)
    val start = days.periods.weekStart(first)
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        WeekdayHeader(days, leading = WEEK_COLUMN)
        (0 until 6).forEach { w ->
            val weekStart = start.plus(w * 7, DateTimeUnit.DAY)
            val week = (0 until 7).map { weekStart.plus(it, DateTimeUnit.DAY) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                WeekTotals(week, days)
                week.forEach { date ->
                    Box(Modifier.weight(1f).aspectRatio(0.72f).alpha(if (date.month == first.month) 1f else 0.4f)) {
                        DayCell(date, days)
                    }
                }
            }
        }
    }
}

/** A week's number (by the ISO rule: the week of its Thursday) with its hours and amount. */
@Composable
private fun WeekTotals(week: List<LocalDate>, days: CalendarDays) {
    val thursday = week.first { it.dayOfWeek == kotlinx.datetime.DayOfWeek.THURSDAY }
    val number = (thursday.dayOfYear - 1) / 7 + 1
    val totals = week.mapNotNull(days::of)
    val worked = totals.fold(Duration.ZERO) { t, d -> t + d.worked }
    val cents = totals.mapNotNull { it.amountCents }.takeIf { it.isNotEmpty() }?.sum()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.width(WEEK_COLUMN - 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$number", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        if (worked > Duration.ZERO) {
            Text(worked.formatHm(), fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            cents?.let { Text(shortMoney(it, days.currency), fontSize = 10.sp, lineHeight = 11.sp, color = muted, maxLines = 1) }
        }
    }
}

@Composable
private fun DayCell(date: LocalDate, days: CalendarDays, showMonth: Boolean = false) {
    val colors = calendarColors()
    val day = days.of(date)
    val content = textColor(day, colors, days)
    val shadow = textShadow(day, days)
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .dayBackground(date, days, colors)
            .clickable { days.onTap(date) },
    ) {
        // Phone calendar events sit under the day's numbers, one bar each. Every event keeps its row for the whole
        // week, so a multi-day event is one continuous bar across the days (bridging the gaps between them).
        // A day too short for all the week's rows shows its own events stacked instead, as many as fit, then "+2".
        // Tapping the day lists them all in full.
        val events = days.eventsOn(date)
        val header = 22.dp + (if (showMonth) 13.dp else 0.dp) + (if (day != null) 15.dp else 0.dp) +
            (if (day?.amountCents != null) 13.dp else 0.dp)
        val room = ((maxHeight - header) / EVENT_BAR).toInt().coerceAtLeast(0)
        val weekLanes = days.lanesInWeek(date)
        val inLanes = events.isNotEmpty() && weekLanes <= room
        val shown = if (events.size <= room) events else events.take((room - 1).coerceAtLeast(0))
        val more = events.size - shown.size
        Column(
            Modifier.fillMaxSize().clipToBounds().padding(vertical = 2.dp, horizontal = 1.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (showMonth) Text(Fmt.monthShort(date), color = content, fontSize = 10.sp, style = TextStyle(shadow = shadow))
            Text(date.dayOfMonth.toString(), color = content, style = MaterialTheme.typography.bodyMedium.copy(shadow = shadow))
            if (day != null) {
                Text(day.worked.formatHm(), color = content, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, style = TextStyle(shadow = shadow))
                day.amountCents?.let {
                    Text(shortMoney(it, days.currency), color = content, fontSize = 10.sp, maxLines = 1, style = TextStyle(shadow = shadow))
                }
            }
            if (events.isNotEmpty() && !inLanes) {
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                shown.forEach { EventBar(it, title = true) }
                if (more > 0) Text("+$more", color = content, fontSize = 8.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold, style = TextStyle(shadow = shadow))
            }
        }
        if (inLanes) {
            val prev = date.minus(1, DateTimeUnit.DAY)
            val next = date.plus(1, DateTimeUnit.DAY)
            val firstColumn = days.periods.weekStart(date) == date
            val lastColumn = days.periods.weekStart(next) == next
            val byLane = events.associateBy { days.laneOf(it, date) }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 2.dp)) {
                (0 until weekLanes).forEach { l ->
                    val e = byLane[l]
                    if (e == null) {
                        androidx.compose.foundation.layout.Spacer(Modifier.height(EVENT_BAR))
                    } else {
                        val fromLeft = !firstColumn && days.eventsOn(prev).any { it.key == e.key }
                        val toRight = !lastColumn && days.eventsOn(next).any { it.key == e.key }
                        EventBar(e, title = !fromLeft, bridgeLeft = fromLeft, insetRight = !toRight)
                    }
                }
            }
        }
    }
}

/** Height of one event bar, its gap included. */
private val EVENT_BAR = 12.dp

/** The gap between day cells, which a continuing bar spans. */
private val DAY_GAP = 4.dp

/**
 * An event as a thin bar in its calendar's color with as much of its name as fits. A bar that carries on from
 * the day before reaches back over the gap to meet it and doesn't repeat the name.
 */
@Composable
private fun EventBar(event: com.timewatch.app.PhoneEvent, title: Boolean, bridgeLeft: Boolean = false, insetRight: Boolean = true) {
    val color = Color(event.color)
    val bridge = with(androidx.compose.ui.platform.LocalDensity.current) { DAY_GAP.roundToPx() }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 1.dp, start = if (bridgeLeft) 0.dp else 1.dp, end = if (insetRight) 1.dp else 0.dp)
            .then(
                if (bridgeLeft) Modifier.layout { measurable, constraints ->
                    val p = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + bridge, maxWidth = constraints.maxWidth + bridge))
                    layout(constraints.maxWidth, p.height) { p.place(-bridge, 0) }
                } else Modifier,
            )
            .height(EVENT_BAR - 1.dp)
            .background(color)
            .padding(horizontal = 2.dp),
    ) {
        if (title) Text(
            event.title,
            color = if (color.luminance() > 0.5f) Color.Black else Color.White,
            fontSize = 8.sp,
            lineHeight = 10.sp,
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
        )
    }
}

/**
 * The year view. Each month is one Canvas (not 30-odd composables), so the 365 days draw quickly.
 * A cell shows the day number near the top and its hours, smaller, under it.
 */
@Composable
fun YearCalendar(year: Int, days: CalendarDays, onMonthClick: (LocalDate) -> Unit) {
    val colors = calendarColors()
    val measurer = rememberTextMeasurer(cacheSize = 64)
    // The screen hands over a new tap function on every update (clock tick, filters). Keying the tap handler on it
    // restarted the handler each time, dropping taps made meanwhile; read the latest one instead.
    val onTap by androidx.compose.runtime.rememberUpdatedState(days.onTap)
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        (1..12).chunked(3).forEach { months ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                months.forEach { m ->
                    val first = LocalDate(year, m, 1)
                    val cells = remember(first, days.periods) { monthCells(first, days.periods) }
                    val rows = cells.size / 7
                    Column(Modifier.weight(1f)) {
                        // The month's name with its total hours beside it.
                        val worked = cells.filterNotNull().fold(Duration.ZERO) { t, d -> t + (days.of(d)?.worked ?: Duration.ZERO) }
                        Row(
                            Modifier.fillMaxWidth().clickable { onMonthClick(first) }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text(
                                Fmt.monthShort(first),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            if (worked > Duration.ZERO) Column(horizontalAlignment = Alignment.End) {
                                Text(worked.formatHm(), fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                cells.filterNotNull().mapNotNull { days.of(it)?.amountCents }.takeIf { it.isNotEmpty() }?.sum()?.let {
                                    Text(
                                        shortMoney(it, days.currency),
                                        fontSize = 10.sp,
                                        lineHeight = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        WeekdayHeader(days, small = true)
                        Canvas(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(7f / rows)
                                .pointerInput(cells) {
                                    detectTapGestures { p ->
                                        val col = (p.x / (size.width / 7f)).toInt().coerceIn(0, 6)
                                        val row = (p.y / (size.height / rows.toFloat())).toInt().coerceIn(0, rows - 1)
                                        cells[row * 7 + col]?.let { onTap(it) }
                                    }
                                },
                        ) {
                            val cellW = size.width / 7f
                            val cellH = size.height / rows
                            val gap = 1.dp.toPx()
                            val numberStyle = TextStyle(fontSize = 7.5.sp, lineHeight = 7.5.sp)
                            val hoursStyle = TextStyle(fontSize = 6.sp, lineHeight = 6.sp, fontWeight = FontWeight.Bold)
                            cells.forEachIndexed { i, date ->
                                if (date == null) return@forEachIndexed
                                val topLeft = Offset((i % 7) * cellW, (i / 7) * cellH)
                                val cell = Size(cellW - gap, cellH - gap)
                                val day = days.of(date)
                                drawDayFill(topLeft, cell, days.parts(date), colors.empty)
                                drawMarks(topLeft, cell, date, days, colors, gap)
                                val color = textColor(day, colors, days)
                                val shadow = textShadow(day, days)
                                val number = measurer.measure(date.dayOfMonth.toString(), numberStyle.copy(shadow = shadow))
                                val top = if (day == null) (cell.height - number.size.height) / 2 else cell.height * 0.02f
                                drawText(number, color, topLeft + Offset((cell.width - number.size.width) / 2, top))
                                // Phone calendar events: a thin line along the bottom in the first event's color.
                                days.eventsOn(date).firstOrNull()?.let { ev ->
                                    val line = 1.5.dp.toPx()
                                    drawRect(Color(ev.color), topLeft + Offset(0f, cell.height - line), Size(cell.width, line))
                                }
                                if (day != null) {
                                    val hours = measurer.measure(shortHours(day.worked), hoursStyle.copy(shadow = shadow))
                                    drawText(
                                        hours, color,
                                        topLeft + Offset((cell.width - hours.size.width) / 2, top + number.size.height),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Hours for a tiny cell: "7.5", or whole hours from 10 up. */
private fun shortHours(d: Duration): String {
    val h = d.toDouble(DurationUnit.HOURS)
    val tenths = kotlin.math.round(h * 10).toLong()
    return if (tenths >= 100) (tenths / 10).toString() else if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
}

/** Dates of [month] padded with leading nulls so the first day lands under its weekday. */
private fun monthCells(month: LocalDate, periods: Periods): List<LocalDate?> {
    val first = LocalDate(month.year, month.month, 1)
    val leading = (first.dayOfWeek.isoDayNumber - periods.firstDayOfWeek.isoDayNumber + 7) % 7
    val dates = generateSequence(first) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it.month == first.month }.toList()
    val cells = List(leading) { null } + dates
    return cells + List((7 - cells.size % 7) % 7) { null }
}

