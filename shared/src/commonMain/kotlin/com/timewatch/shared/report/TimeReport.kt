package com.timewatch.shared.report

import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.dailyTotals
import com.timewatch.shared.model.totalAmount
import com.timewatch.shared.model.totalWorked
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

data class ReportRow(
    val date: LocalDate,
    val start: LocalDateTime,
    /** Null while the entry is still running. */
    val end: LocalDateTime?,
    val client: String,
    val project: String,
    val task: String,
    val breaks: Duration,
    val worked: Duration,
    val hourlyRateCents: Long?,
    val amountCents: Long?,
    val note: String,
)

data class DayTotal(val date: LocalDate, val worked: Duration)

data class TimeReport(
    val from: LocalDate,
    /** Inclusive. */
    val to: LocalDate,
    /** Client the report was filtered to, or null for all clients. */
    val clientName: String?,
    val rows: List<ReportRow>,
    val days: List<DayTotal>,
    val total: Duration,
    /** Null when no entry in the report has a rate. */
    val totalAmountCents: Long?,
) {
    val daysWorked: Int get() = days.count { it.worked > Duration.ZERO }
}

object ReportBuilder {
    /**
     * Builds a timesheet for local dates [from]..[to] inclusive from already-filtered [entries].
     * Entries crossing the edges are clipped to the period.
     */
    fun build(
        entries: List<TimeEntry>,
        from: LocalDate,
        to: LocalDate,
        periods: Periods,
        now: Instant,
        catalog: Catalog,
        clientName: String? = null,
    ): TimeReport {
        val range = periods.dates(from, to.plus(1, DateTimeUnit.DAY))
        val tz = periods.timeZone
        val inRange = entries.filter { it.span(now).intersect(range) != null }
        val rows = inRange.sortedBy { it.start }.map { entry ->
            val start = entry.start.toLocalDateTime(tz)
            ReportRow(
                date = start.date,
                start = start,
                end = entry.end?.toLocalDateTime(tz),
                client = catalog.client(entry.work.clientId)?.name.orEmpty(),
                project = catalog.project(entry.work.projectId)?.name.orEmpty(),
                task = catalog.task(entry.work.taskId)?.name.orEmpty(),
                breaks = entry.paused(now),
                worked = entry.workedWithin(range, now),
                hourlyRateCents = entry.hourlyRateCents,
                amountCents = entry.amountWithin(range, now),
                note = entry.note,
            )
        }
        val daily = inRange.dailyTotals(periods, now)
        val days = generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }
            .takeWhile { it <= to }
            .map { DayTotal(it, daily[it] ?: Duration.ZERO) }
            .toList()
        return TimeReport(
            from, to, clientName, rows, days,
            total = inRange.totalWorked(range, now),
            totalAmountCents = inRange.totalAmount(range, now),
        )
    }
}

object CsvExporter {
    fun toCsv(report: TimeReport, currency: String): String = buildString {
        appendLine(
            row(
                "Date", "Start", "End", "Client", "Project", "Task", "Break (h:mm)", "Worked (h:mm)",
                "Worked (hours)", "Rate/h", "Amount", "Note",
            )
        )
        report.rows.forEach { r ->
            appendLine(
                row(
                    r.date.toString(),
                    r.start.time.hhmm(),
                    r.end?.let { if (it.date == r.date) it.time.hhmm() else "${it.date} ${it.time.hhmm()}" } ?: "running",
                    r.client, r.project, r.task,
                    r.breaks.formatHm(),
                    r.worked.formatHm(),
                    r.worked.formatDecimalHours(),
                    r.hourlyRateCents?.let { formatMoney(it, currency) }.orEmpty(),
                    r.amountCents?.let { formatMoney(it, currency) }.orEmpty(),
                    r.note,
                )
            )
        }
        appendLine(
            row(
                "Total", "", "", "", "", "", "", report.total.formatHm(), report.total.formatDecimalHours(), "",
                report.totalAmountCents?.let { formatMoney(it, currency) }.orEmpty(), "",
            )
        )
    }

    private fun row(vararg cells: String) = cells.joinToString(",") { escape(it) }

    private fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\""
        else value

    private fun LocalTime.hhmm() = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}
