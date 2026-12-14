package com.timewatch.shared.report

import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.totalWorked
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

data class ReportRow(
    val date: LocalDate,
    val start: LocalDateTime,
    /** Null while the entry is still running. */
    val end: LocalDateTime?,
    val breaks: Duration,
    val worked: Duration,
    val note: String,
)

data class DayTotal(val date: LocalDate, val worked: Duration)

data class TimeReport(
    val from: LocalDate,
    /** Inclusive. */
    val to: LocalDate,
    val rows: List<ReportRow>,
    val days: List<DayTotal>,
    val total: Duration,
) {
    val daysWorked: Int get() = days.count { it.worked > Duration.ZERO }
}

object ReportBuilder {
    /** Builds a timesheet for local dates [from]..[to] inclusive. Entries crossing the edges are clipped. */
    fun build(entries: List<TimeEntry>, from: LocalDate, to: LocalDate, periods: Periods, now: Instant): TimeReport {
        val range = periods.dates(from, to.plus(1, DateTimeUnit.DAY))
        val tz = periods.timeZone
        val rows = entries
            .filter { it.span(now).intersect(range) != null }
            .sortedBy { it.start }
            .map { entry ->
                val start = entry.start.toLocalDateTime(tz)
                ReportRow(
                    date = start.date,
                    start = start,
                    end = entry.end?.toLocalDateTime(tz),
                    breaks = entry.paused(now),
                    worked = entry.workedWithin(range, now),
                    note = entry.note,
                )
            }
        val days = generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }
            .takeWhile { it <= to }
            .map { DayTotal(it, entries.totalWorked(periods.day(it), now)) }
            .toList()
        return TimeReport(from, to, rows, days, entries.totalWorked(range, now))
    }
}

object CsvExporter {
    fun toCsv(report: TimeReport): String = buildString {
        appendLine(row("Date", "Start", "End", "Break (h:mm)", "Worked (h:mm)", "Worked (hours)", "Note"))
        report.rows.forEach { r ->
            appendLine(
                row(
                    r.date.toString(),
                    r.start.time.hhmm(),
                    r.end?.let { if (it.date == r.date) it.time.hhmm() else "${it.date} ${it.time.hhmm()}" } ?: "running",
                    r.breaks.formatHm(),
                    r.worked.formatHm(),
                    r.worked.formatDecimalHours(),
                    r.note,
                )
            )
        }
        appendLine(row("Total", "", "", "", report.total.formatHm(), report.total.formatDecimalHours(), ""))
    }

    private fun row(vararg cells: String) = cells.joinToString(",") { escape(it) }

    private fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\""
        else value

    private fun kotlinx.datetime.LocalTime.hhmm() =
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}
