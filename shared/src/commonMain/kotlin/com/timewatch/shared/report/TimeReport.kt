package com.timewatch.shared.report

import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.formatMiles
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.pay.Timesheet
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import com.timewatch.shared.time.formatClockHm
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

data class ReportRow(
    val entryId: String,
    /** Working day the entry belongs to. */
    val date: LocalDate,
    val start: LocalDateTime,
    /** Null while the entry is still running. */
    val end: LocalDateTime?,
    val client: String,
    val project: String,
    val task: String,
    val breaks: Duration,
    val worked: Duration,
    val overtime: Duration,
    val hourlyRateCents: Long?,
    val amountCents: Long?,
    val note: String,
    val billingStatus: BillingStatus,
    /** Miles driven, in tenths of a mile. */
    val mileageTenths: Int = 0,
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
    val overtime: Duration,
    /** Null when no entry in the report has a rate. */
    val totalAmountCents: Long?,
    /** Set when the report is an invoice; shown in its heading. */
    val invoiceNumber: String? = null,
) {
    val mileageTenths: Int get() = rows.sumOf { it.mileageTenths }
    val daysWorked: Int get() = days.count { it.worked > Duration.ZERO }
}

/** What an exported invoice/timesheet shows. */
/** A column of the invoice PDF. Notes are not a column: they print on a line under each entry. */
enum class InvoiceColumn(val label: String) {
    Date("Date"),
    Time("Time"),
    Client("Client"),
    Project("Project"),
    Task("Task"),
    Rate("Rate"),
    Hours("Hours"),
    Break("Break"),
    Overtime("Overtime"),
    Miles("Miles"),
    DecimalHours("Hours (decimal)"),
    Status("Status"),
    Amount("Amount"),
    ;

    /** Money columns are left out when amounts are hidden. */
    val isMoney: Boolean get() = this == Rate || this == Amount

    companion object {
        val DEFAULT: List<InvoiceColumn> = listOf(Date, Time, Project, Task, Rate, Hours, Break, Overtime, Amount)
    }
}

/** Who the invoice is from (with an optional logo file) and who it is billed to. */
/** Where the logo goes next to your business details (which sit at the top right of the page). */
enum class LogoPosition(val label: String) { Left("Left of my details"), Right("Right of my details"), Above("Above my details") }

data class InvoiceHeader(
    val businessName: String = "",
    val business: com.timewatch.shared.model.ContactInfo = com.timewatch.shared.model.ContactInfo(),
    val logo: com.timewatch.shared.model.LogoImage? = null,
    val logoPosition: LogoPosition = LogoPosition.Left,
    val billTo: com.timewatch.shared.model.ContactInfo = com.timewatch.shared.model.ContactInfo(),
    /** When the invoice was created; null for one not created yet (printed as today). */
    val created: kotlinx.datetime.LocalDate? = null,
)

/** How to export: the columns in order, the header, and an invoice's line items and tax (listed after the time). */
data class ExportOptions(
    val showAmounts: Boolean = true,
    val showNotes: Boolean = true,
    val extras: com.timewatch.shared.model.InvoiceExtras = com.timewatch.shared.model.InvoiceExtras(),
    val columns: List<InvoiceColumn> = InvoiceColumn.DEFAULT,
    val header: InvoiceHeader = InvoiceHeader(),
    /** Sections with their own subtotals; [ReportGrouping.None] is one plain list. */
    val groupBy: ReportGrouping = ReportGrouping.None,
    /** Where a week starts, for [ReportGrouping.Week]. */
    val firstDayOfWeek: kotlinx.datetime.DayOfWeek = kotlinx.datetime.DayOfWeek.MONDAY,
) {
    /** The columns to print: amounts hidden drops the money columns. */
    val shownColumns: List<InvoiceColumn> get() = columns.filter { showAmounts || !it.isMoney }
}

/** How an invoice's entries are split into sections, each with a subtotal. */
enum class ReportGrouping(val label: String) {
    None("None"), Day("Day"), Week("Week"), Month("Month"), Client("Client"), Project("Project"), Task("Task");

    companion object {
        fun of(name: String?): ReportGrouping = entries.firstOrNull { it.name == name } ?: None
    }
}

/**
 * One section: [date] is the day / week start / month start for date groupings, [name] the client,
 * project or task name (blank: none) for the others.
 */
data class ReportGroup(val by: ReportGrouping, val date: LocalDate?, val name: String, val rows: List<ReportRow>) {
    val worked: Duration get() = rows.fold(Duration.ZERO) { t, r -> t + r.worked }
    val overtime: Duration get() = rows.fold(Duration.ZERO) { t, r -> t + r.overtime }
    val mileageTenths: Int get() = rows.sumOf { it.mileageTenths }
    /** Null when none of its rows has an amount. */
    val amountCents: Long? get() = rows.mapNotNull { it.amountCents }.takeIf { it.isNotEmpty() }?.sum()
}

/** The report's rows in sections: dates in order; names alphabetically with "none" last. Rows keep their order. */
fun TimeReport.groups(by: ReportGrouping, firstDayOfWeek: kotlinx.datetime.DayOfWeek = kotlinx.datetime.DayOfWeek.MONDAY): List<ReportGroup> {
    fun weekStart(d: LocalDate) = d.minus((d.dayOfWeek.isoDayNumber - firstDayOfWeek.isoDayNumber + 7) % 7, DateTimeUnit.DAY)
    return when (by) {
        ReportGrouping.None -> listOf(ReportGroup(by, null, "", rows))
        ReportGrouping.Day, ReportGrouping.Week, ReportGrouping.Month -> rows.groupBy { r ->
            when (by) {
                ReportGrouping.Day -> r.date
                ReportGrouping.Week -> weekStart(r.date)
                else -> LocalDate(r.date.year, r.date.month, 1)
            }
        }.toSortedMap().map { (d, list) -> ReportGroup(by, d, "", list) }
        ReportGrouping.Client, ReportGrouping.Project, ReportGrouping.Task -> rows.groupBy { r ->
            when (by) {
                ReportGrouping.Client -> r.client
                ReportGrouping.Project -> r.project
                else -> r.task
            }
        }.entries.sortedWith(compareBy({ it.key.isBlank() }, { it.key.lowercase() })).map { (n, list) -> ReportGroup(by, null, n, list) }
    }
}

object ReportBuilder {
    /**
     * Timesheet for working days [from]..[to] inclusive. [filter] picks the entries (e.g. one client);
     * [timesheet] must contain all entries so overtime is counted correctly.
     */
    fun build(
        timesheet: Timesheet,
        from: LocalDate,
        to: LocalDate,
        catalog: Catalog,
        clientName: String? = null,
        /**
         * For invoices: an entry belongs to the day it starts and counts in full, even when it runs past [to],
         * because the whole entry is marked invoiced. False counts only the time worked inside the range.
         */
        wholeEntries: Boolean = false,
        filter: (TimeEntry) -> Boolean = { true },
    ): TimeReport {
        if (wholeEntries) return buildWhole(timesheet, from, to, catalog, clientName, filter)
        val toExclusive = to.plus(1, DateTimeUnit.DAY)
        val rows = timesheet.entries(from, toExclusive, filter).map { row(it, timesheet, catalog, from, to, from, toExclusive) }
        val daily = timesheet.daily(filter)
        return report(
            from, to, clientName, rows, daily,
            timesheet.worked(from, toExclusive, filter), timesheet.overtime(from, toExclusive, filter), timesheet.amount(from, toExclusive, filter),
        )
    }

    private fun buildWhole(
        timesheet: Timesheet, from: LocalDate, to: LocalDate, catalog: Catalog, clientName: String?, filter: (TimeEntry) -> Boolean,
    ): TimeReport {
        val rows = timesheet.pieces.map { it.entry }.distinctBy { it.id }
            .filter { timesheet.periods.dateOf(it.start) in from..to && filter(it) }
            .map { row(it, timesheet, catalog, from, to, null, null) }
        return report(
            from, to, clientName, rows, rows.groupBy { it.date }.mapValues { (_, l) -> l.fold(Duration.ZERO) { t, r -> t + r.worked } },
            rows.fold(Duration.ZERO) { t, r -> t + r.worked }, rows.fold(Duration.ZERO) { t, r -> t + r.overtime },
            rows.mapNotNull { it.amountCents }.takeIf { it.isNotEmpty() }?.sum(),
        )
    }

    /** One entry's line, counting its work in [countFrom, countTo) (null: all of it). */
    private fun row(
        entry: TimeEntry, timesheet: Timesheet, catalog: Catalog, from: LocalDate, to: LocalDate, countFrom: LocalDate?, countTo: LocalDate?,
    ): ReportRow {
        val tz = timesheet.periods.timeZone
        val now = timesheet.now
        return ReportRow(
                entryId = entry.id,
                date = timesheet.periods.dateOf(entry.start).coerceIn(from, to),
                start = entry.start.toLocalDateTime(tz),
                end = entry.end?.toLocalDateTime(tz),
                client = catalog.client(entry.work.clientId)?.name.orEmpty(),
                project = catalog.project(entry.work.projectId)?.name.orEmpty(),
                task = catalog.task(entry.work.taskId)?.name.orEmpty(),
                breaks = entry.paused(now),
                worked = timesheet.entryWorked(entry.id, countFrom, countTo),
                overtime = timesheet.entryOvertime(entry.id, countFrom, countTo),
                hourlyRateCents = entry.hourlyRateCents,
                amountCents = timesheet.entryAmount(entry.id, countFrom, countTo),
                note = entry.note,
                billingStatus = entry.billingStatus,
                mileageTenths = entry.mileageTenths,
            )
    }

    private fun report(
        from: LocalDate, to: LocalDate, clientName: String?, rows: List<ReportRow>, daily: Map<LocalDate, Duration>,
        total: Duration, overtime: Duration, amountCents: Long?,
    ): TimeReport {
        val days = generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }
            .takeWhile { it <= to }
            .map { DayTotal(it, daily[it] ?: Duration.ZERO) }
            .toList()
        return TimeReport(
            from, to, clientName, rows, days,
            total = total,
            overtime = overtime,
            totalAmountCents = amountCents,
        )
    }
}

object CsvExporter {
    fun toCsv(report: TimeReport, currency: String, options: ExportOptions = ExportOptions()): String = buildString {
        val money = options.showAmounts
        fun line(vararg cells: String?) = appendLine(cells.filterNotNull().joinToString(",") { escape(it) })

        line(
            "Date", "Start", "End", "Client", "Project", "Task", "Break (h:mm)", "Worked (h:mm)", "Worked (hours)",
            "Overtime (h:mm)", "Miles",
            if (money) "Rate/h" else null, if (money) "Amount" else null,
            "Status", if (options.showNotes) "Note" else null,
        )
        report.rows.forEach { r ->
            line(
                r.date.toString(),
                r.start.time.hhmm(),
                r.end?.let { if (it.date == r.start.date) it.time.hhmm() else "${it.date} ${it.time.hhmm()}" } ?: "running",
                r.client, r.project, r.task,
                r.breaks.formatClockHm(),
                r.worked.formatClockHm(),
                r.worked.formatDecimalHours(),
                r.overtime.formatClockHm(),
                if (r.mileageTenths > 0) formatMiles(r.mileageTenths) else "",
                if (money) r.hourlyRateCents?.let { formatMoney(it, currency) }.orEmpty() else null,
                if (money) r.amountCents?.let { formatMoney(it, currency) }.orEmpty() else null,
                r.billingStatus.label,
                if (options.showNotes) r.note else null,
            )
        }
        line(
            "Total", "", "", "", "", "", "", report.total.formatClockHm(), report.total.formatDecimalHours(), report.overtime.formatClockHm(),
            if (report.mileageTenths > 0) formatMiles(report.mileageTenths) else "",
            if (money) "" else null,
            if (money) report.totalAmountCents?.let { formatMoney(it, currency) }.orEmpty() else null,
            "", if (options.showNotes) "" else null,
        )
        val extras = options.extras
        if (!extras.isEmpty) {
            appendLine()
            line("Item", "Quantity", "Unit price", "Markup", "Taxable", "Amount")
            extras.items.forEach { i ->
                line(
                    i.description, com.timewatch.shared.model.formatThousandths(i.quantityThousandths), formatMoney(i.unitCents, currency),
                    if (i.markupThousandths > 0) com.timewatch.shared.model.formatPercent(i.markupThousandths) else "",
                    if (i.taxable) "Yes" else "", formatMoney(i.amountCents, currency),
                )
            }
            if (extras.taxCents > 0) line(extras.taxLabel(), "", "", "", "", formatMoney(extras.taxCents, currency))
            if (extras.adjustCents != 0L) line(extras.adjustLabel(), "", "", "", "", formatMoney(extras.adjustCents, currency))
            line("Invoice total", "", "", "", "", formatMoney(extras.totalCents, currency))
        }
    }

    private fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\""
        else value

    private fun LocalTime.hhmm() = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}
