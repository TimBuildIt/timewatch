package com.timewatch.app.ui.reports

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.Bundle
import android.os.CancellationSignal
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.util.Log
import androidx.core.content.FileProvider
import com.timewatch.app.ui.Fmt
import com.timewatch.shared.model.formatPhone
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.model.formatMiles
import com.timewatch.shared.report.CsvExporter
import com.timewatch.shared.report.ExportOptions
import com.timewatch.shared.report.InvoiceColumn
import com.timewatch.shared.report.LogoPosition
import com.timewatch.shared.report.ReportGroup
import com.timewatch.shared.report.ReportGrouping
import com.timewatch.shared.report.groups
import com.timewatch.shared.report.TimeReport
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.io.File
import java.io.IOException
import kotlin.time.Duration

/** Rendered preview pages, plus how many pages the whole document has. */
class PdfPreviewPages(val pages: List<Bitmap>, val pageCount: Int)

/** Writes a report to a file in the app cache and opens the Android share sheet for it. */
object ReportExporter {

    fun shareCsv(context: Context, report: TimeReport, currency: String, options: ExportOptions, onError: (String) -> Unit) =
        export(context, onError) {
            val file = File(reportsDir(context), "${baseName(report, options)}.csv")
            // BOM so Excel opens the file as UTF-8.
            file.writeText("﻿" + CsvExporter.toCsv(report, currency, options))
            file to "text/csv"
        }

    fun sharePdf(context: Context, report: TimeReport, currency: String, options: ExportOptions, onError: (String) -> Unit) =
        export(context, onError) {
            val file = File(reportsDir(context), "${baseName(report, options)}.pdf")
            TimesheetPdf.write(report, currency, options, file)
            file to "application/pdf"
        }

    /** Opens the Android print dialog for the report as a PDF. [context] must be an Activity. */
    fun print(context: Context, report: TimeReport, currency: String, options: ExportOptions, onError: (String) -> Unit) {
        try {
            val file = File(reportsDir(context), "${baseName(report, options)}.pdf")
            TimesheetPdf.write(report, currency, options, file)
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
            val adapter = PdfPrintAdapter(file) { paper -> TimesheetPdf.write(report, currency, options, file, paper) }
            printManager.print(file.nameWithoutExtension, adapter, null)
        } catch (e: IOException) {
            Log.e("Timewatch", "Print failed", e)
            onError("Couldn't prepare the document: ${e.message}")
        } catch (e: RuntimeException) {
            Log.e("Timewatch", "Print failed", e)
            onError("Printing isn't available: ${e.message}")
        }
    }

    /** Renders the first [maxPages] pages of the PDF at [widthPx] for an on-screen preview. Call off the main thread. */
    fun renderPreview(context: Context, report: TimeReport, currency: String, options: ExportOptions, widthPx: Int, maxPages: Int = 3): PdfPreviewPages {
        val file = File(reportsDir(context), "preview.pdf")
        TimesheetPdf.write(report, currency, options, file)
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                val pages = (0 until minOf(maxPages, renderer.pageCount)).map { i ->
                    renderer.openPage(i).use { page ->
                        val bitmap = Bitmap.createBitmap(widthPx, widthPx * page.height / page.width, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    }
                }
                return PdfPreviewPages(pages, renderer.pageCount)
            }
        }
    }

    private fun export(context: Context, onError: (String) -> Unit, write: () -> Pair<File, String>) {
        try {
            val (file, mime) = write()
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, "Export report"))
        } catch (e: IOException) {
            Log.e("Timewatch", "Export failed", e)
            onError("Couldn't write the report: ${e.message}")
        } catch (e: ActivityNotFoundException) {
            onError("No app available to share the report.")
        }
    }

    private fun reportsDir(context: Context) = File(context.cacheDir, "reports").apply { mkdirs() }

    private fun baseName(report: TimeReport, options: ExportOptions): String {
        val client = report.clientName?.let { "_" + it.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-') }.orEmpty()
        report.invoiceNumber?.let { return (if (options.showAmounts) "invoice_" else "report_") + it.replace(Regex("[^A-Za-z0-9-]+"), "-") + client }
        return "timesheet${client}_${report.from}_${report.to}"
    }
}

/** A paper size in PDF points (1/72 inch), and the margin around the content. */
private data class PaperSize(val width: Int, val height: Int, val margin: Float = 40f) {
    companion object {
        val LETTER = PaperSize(612, 792)
        val A4 = PaperSize(595, 842)

        /** Letter where it is the usual paper (US, Canada, Mexico and a few more), A4 elsewhere. */
        fun forLocale(): PaperSize =
            if (java.util.Locale.getDefault().country in setOf("US", "CA", "MX", "PH", "CL", "CO", "VE", "GT", "PR")) LETTER else A4
    }
}

/**
 * Hands the PDF to the print framework, drawn again for the paper the printer is set to, so it is
 * centred and nothing is cut off at the edges.
 */
private class PdfPrintAdapter(private val file: File, private val draw: (PaperSize) -> Unit) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, cancel: CancellationSignal?,
        callback: LayoutResultCallback, extras: Bundle?,
    ) {
        if (cancel?.isCanceled == true) return callback.onLayoutCancelled()
        try {
            val media = newAttributes.mediaSize
            val margins = newAttributes.minMargins
            val paper = if (media == null) PaperSize.forLocale() else {
                val w = media.widthMils * 72 / 1000
                val h = media.heightMils * 72 / 1000
                // At least the printer's own unprintable edge, so the page isn't shrunk off-centre to fit.
                val edge = margins?.let { maxOf(it.leftMils, it.rightMils, it.topMils, it.bottomMils) * 72f / 1000f } ?: 0f
                PaperSize(minOf(w, h), maxOf(w, h), maxOf(36f, edge + 18f))
            }
            draw(paper)
        } catch (e: IOException) {
            Log.e("Timewatch", "Print layout failed", e)
            return callback.onLayoutFailed(e.message)
        }
        val info = PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build()
        callback.onLayoutFinished(info, true)
    }

    override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
        try {
            file.inputStream().use { input -> java.io.FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
            if (cancel?.isCanceled == true) callback.onWriteCancelled() else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: IOException) {
            Log.e("Timewatch", "Print write failed", e)
            callback.onWriteFailed(e.message)
        }
    }
}

/**
 * Paginated invoice / report drawn with the platform PDF API (no extra dependencies).
 * Columns are sized to what they hold, so numbers are never cut; text columns share the rest and wrap.
 */
private object TimesheetPdf {
    private const val ROW_H = 15f
    private const val LINE_H = 11f
    private const val PAD = 8f
    private const val BASE_TEXT = 9f

    private enum class Align { Left, Right }

    private fun isText(c: InvoiceColumn) = c == InvoiceColumn.Client || c == InvoiceColumn.Project || c == InvoiceColumn.Task
    private fun alignOf(c: InvoiceColumn) = when (c) {
        InvoiceColumn.Rate, InvoiceColumn.Hours, InvoiceColumn.Break, InvoiceColumn.Overtime, InvoiceColumn.Miles,
        InvoiceColumn.DecimalHours, InvoiceColumn.Amount -> Align.Right
        else -> Align.Left
    }

    fun write(report: TimeReport, currency: String, options: ExportOptions, file: File, paper: PaperSize = PaperSize.forLocale()) {
        val pageW = paper.width
        val pageH = paper.height
        val margin = paper.margin
        val usable = pageW - 2 * margin
        val isReport = !options.showAmounts

        val title = Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val text = Paint().apply { textSize = BASE_TEXT; isAntiAlias = true }
        val bold = Paint(text).apply { typeface = Typeface.DEFAULT_BOLD }
        val noteText = Paint(text).apply { textSize = BASE_TEXT - 1; color = Color.rgb(90, 90, 90) }
        val line = Paint().apply { strokeWidth = 0.5f }

        // ---- What every cell says, worked out first so the columns can be sized to it.
        val columns = options.shownColumns.ifEmpty { listOf(InvoiceColumn.Date, InvoiceColumn.Hours) }
        fun header(c: InvoiceColumn) = if (c == InvoiceColumn.DecimalHours) "Hours" else c.label
        var lastDate: kotlinx.datetime.LocalDate? = null
        val rows = report.rows.map { r ->
            val end = r.end?.let { if (it.date == r.start.date) Fmt.time(it.time) else "${Fmt.time(it.time)} (${it.date.dayOfMonth})" } ?: "running"
            columns.associateWith { c ->
                when (c) {
                    InvoiceColumn.Date -> Fmt.dayShort(r.date)
                    InvoiceColumn.Time -> "${Fmt.time(r.start.time)} – $end"
                    InvoiceColumn.Client -> r.client
                    InvoiceColumn.Project -> r.project
                    InvoiceColumn.Task -> r.task
                    InvoiceColumn.Rate -> r.hourlyRateCents?.let { formatMoney(it, currency) }.orEmpty()
                    InvoiceColumn.Hours -> r.worked.formatHm()
                    InvoiceColumn.Break -> if (r.breaks > Duration.ZERO) r.breaks.formatHm() else ""
                    InvoiceColumn.Overtime -> if (r.overtime > Duration.ZERO) r.overtime.formatHm() else ""
                    InvoiceColumn.Miles -> if (r.mileageTenths > 0) formatMiles(r.mileageTenths) else ""
                    InvoiceColumn.DecimalHours -> r.worked.formatDecimalHours()
                    InvoiceColumn.Status -> r.billingStatus.label
                    InvoiceColumn.Amount -> r.amountCents?.let { formatMoney(it, currency) }.orEmpty()
                }
            }
        }
        fun totalsOf(label: String, worked: Duration, overtime: Duration, miles: Int, amount: Long?) = buildMap {
            put(columns.first(), label)
            put(InvoiceColumn.Hours, worked.formatHm())
            put(InvoiceColumn.DecimalHours, worked.formatDecimalHours())
            put(InvoiceColumn.Overtime, if (overtime > Duration.ZERO) overtime.formatHm() else "")
            put(InvoiceColumn.Miles, if (miles > 0) formatMiles(miles) else "")
            if (options.showAmounts) put(InvoiceColumn.Amount, amount?.let { formatMoney(it, currency) }.orEmpty())
        }.filterKeys { it in columns }
        val totals = totalsOf("Total", report.total, report.overtime, report.mileageTenths, report.totalAmountCents)
        // Sections ("Group by"), each with a heading and a subtotal line.
        val grouping = options.groupBy
        val grouped = grouping != ReportGrouping.None
        val groups = report.groups(grouping, options.firstDayOfWeek)
        val rowIndex = report.rows.withIndex().associate { it.value.entryId to it.index }
        fun groupTitle(g: ReportGroup) = when (g.by) {
            ReportGrouping.None -> ""
            ReportGrouping.Day -> Fmt.dayLong(g.date!!)
            ReportGrouping.Week -> "Week of ${Fmt.date(g.date!!)}"
            ReportGrouping.Month -> Fmt.monthYear(g.date!!)
            ReportGrouping.Client -> g.name.ifBlank { "No client" }
            ReportGrouping.Project -> g.name.ifBlank { "No project" }
            ReportGrouping.Task -> g.name.ifBlank { "No task" }
        }

        // ---- Column widths at the base size: numbers and dates as wide as their widest value.
        fun natural(c: InvoiceColumn): Float = maxOf(
            bold.measureText(header(c)),
            rows.maxOfOrNull { text.measureText(it[c].orEmpty()) } ?: 0f,
            totals[c]?.let(bold::measureText) ?: 0f,
            if (grouped && c == columns.first()) bold.measureText("Subtotal") else 0f,
        ) + PAD
        val naturals = columns.map(::natural)
        val textMin = columns.map { c -> if (isText(c)) maxOf(bold.measureText(header(c)) + PAD, 48f) else 0f }
        val fixedSum = columns.indices.filterNot { isText(columns[it]) }.sumOf { naturals[it].toDouble() }.toFloat()
        val needed = fixedSum + textMin.sum()
        // Too many columns for the paper: everything gets smaller rather than cut.
        val scale = if (needed > usable) (usable / needed).coerceAtLeast(0.55f) else 1f
        if (scale < 1f) listOf(text, bold, noteText).forEach { it.textSize *= scale }
        val widths = naturals.map { it * scale }.toMutableList()
        val textCols = columns.indices.filter { isText(columns[it]) }
        var free = usable - columns.indices.filterNot { it in textCols }.sumOf { widths[it].toDouble() }.toFloat()
        if (textCols.isEmpty()) {
            // Only fixed columns: spread them over the full width, so the table lines up with the header.
            val sum = widths.sum()
            if (sum < usable) widths.indices.forEach { widths[it] = widths[it] * usable / sum }
        } else {
            // Text columns: the narrow ones get what they need, the rest share what is left (and wrap).
            var left = textCols.sortedBy { widths[it] }
            while (left.isNotEmpty()) {
                val share = free / left.size
                val i = left.first()
                if (widths[i] <= share) { free -= widths[i]; left = left.drop(1) }
                else { left.forEach { widths[it] = maxOf(share, textMin[it] * scale) }; free = 0f; left = emptyList() }
            }
            // Room to spare goes to the text columns.
            if (free > 0) textCols.forEach { widths[it] += free / textCols.size }
        }
        val xs = widths.runningFold(margin) { x, w -> x + w }
        val tableRight = margin + usable

        val doc = PdfDocument()
        var pageNo = 0
        lateinit var page: PdfDocument.Page
        var y = 0f

        fun fit(value: String, width: Float, paint: Paint): String {
            if (width <= 0) return ""
            val n = paint.breakText(value, true, width, null)
            return if (n < value.length) value.take((n - 1).coerceAtLeast(0)) + "…" else value
        }

        fun drawCell(i: Int, value: String, paint: Paint, atY: Float = y) {
            if (value.isEmpty()) return
            val last = i == columns.lastIndex
            if (alignOf(columns[i]) == Align.Right) {
                val v = fit(value, widths[i] - PAD / 2, paint)
                page.canvas.drawText(v, xs[i] + widths[i] - (if (last) 0f else PAD) - paint.measureText(v), atY, paint)
            } else {
                page.canvas.drawText(fit(value, widths[i] - PAD / 2, paint), xs[i], atY, paint)
            }
        }

        fun tableHeader() {
            y += ROW_H
            columns.forEachIndexed { i, c -> drawCell(i, header(c), bold) }
            page.canvas.drawLine(margin, y + 4, tableRight, y + 4, line)
            y += 4
        }

        /** Left-aligned lines, returns the y after them. */
        fun lines(values: List<String>, x: Float, startY: Float, paint: Paint, width: Float): Float {
            var ly = startY
            values.filter { it.isNotBlank() }.flatMap { it.lines() }.forEach { l ->
                ly += 12f
                page.canvas.drawText(fit(l, width, paint), x, ly, paint)
            }
            return ly
        }

        fun startPage() {
            if (pageNo > 0) doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            y = margin
        }

        fun newPage() {
            startPage()
            lastDate = null
            if (pageNo == 1) {
                val h = options.header
                val right = pageW - margin
                val name = Paint(bold).apply { textSize = 12f }
                val small = Paint(text).apply { textSize = BASE_TEXT }
                // Your details, right-aligned at the top right.
                val detailLines = buildList {
                    if (h.businessName.isNotBlank()) add(h.businessName to name)
                    listOf(h.business.address, formatPhone(h.business.phone), h.business.email).filter { it.isNotBlank() }
                        .flatMap { it.lines() }.filter { it.isNotBlank() }.forEach { add(it to small) }
                }
                val maxText = minOf(220f, usable / 2)
                val textW = detailLines.maxOfOrNull { (l, p) -> minOf(p.measureText(l), maxText) } ?: 0f
                val textH = detailLines.sumOf { (_, p) -> if (p === name) 15.0 else 12.0 }.toFloat()
                val logo = h.logo?.let { android.graphics.BitmapFactory.decodeByteArray(it.png, 0, it.png.size) }
                val logoSize = logo?.let { bmp ->
                    val s = minOf(60f / bmp.height, 140f / bmp.width)
                    android.graphics.PointF(bmp.width * s, bmp.height * s)
                }
                val gap = 10f
                var textRight = right
                var textTop = margin
                var logoRect: android.graphics.RectF? = null
                if (logo != null && logoSize != null) {
                    val (lw, lh) = logoSize.x to logoSize.y
                    logoRect = when {
                        detailLines.isEmpty() -> android.graphics.RectF(right - lw, margin, right, margin + lh)
                        h.logoPosition == LogoPosition.Above -> android.graphics.RectF(right - lw, margin, right, margin + lh).also { textTop = it.bottom + 6f }
                        h.logoPosition == LogoPosition.Right -> android.graphics.RectF(right - lw, margin, right, margin + lh).also { textRight = it.left - gap }
                        else -> android.graphics.RectF(right - textW - gap - lw, margin, right - textW - gap, margin + lh)
                    }
                    page.canvas.drawBitmap(logo, null, logoRect, Paint().apply { isFilterBitmap = true })
                }
                var ty = textTop
                detailLines.forEach { (l, p) ->
                    ty += if (p === name) 15f else 12f
                    val v = fit(l, maxText, p)
                    page.canvas.drawText(v, textRight - p.measureText(v), ty, p)
                }
                val rightBottom = maxOf(if (detailLines.isEmpty()) margin else textTop + textH, logoRect?.bottom ?: margin)

                // Invoice number (or "Report"), the client and dates on the left.
                val leftWidth = (logoRect?.left?.let { minOf(it, textRight - textW) } ?: (textRight - textW)) - margin - gap
                var ly = margin + 18f
                val heading = report.invoiceNumber?.let { if (isReport) "Report $it" else "Invoice $it" } ?: if (isReport) "Report" else "Timesheet"
                page.canvas.drawText(fit(heading, leftWidth, title), margin, ly, title)
                ly += 8f
                report.clientName?.let {
                    ly += 14f
                    page.canvas.drawText(fit(if (isReport) it else "Bill to: $it", leftWidth, bold), margin, ly, bold)
                    ly = lines(listOf(h.billTo.address, formatPhone(h.billTo.phone), h.billTo.email), margin, ly, small, leftWidth)
                }
                ly += 14f
                page.canvas.drawText("${Fmt.date(report.from)} – ${Fmt.date(report.to)}", margin, ly, small)
                ly += 12f
                val created = h.created ?: Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
                page.canvas.drawText("Created ${Fmt.date(created)}", margin, ly, small)
                y = maxOf(ly, rightBottom) + 10f
            }
            tableHeader()
        }

        newPage()
        groups.forEach { g ->
          if (grouped) {
            // Heading, kept with at least one row and its subtotal.
            if (y + ROW_H * 3 + 6 > pageH - margin) newPage()
            y += ROW_H + 4
            page.canvas.drawText(fit(groupTitle(g), usable, bold), margin, y, bold)
            y += 2
            lastDate = null
          }
          g.rows.forEach { r ->
            val index = rowIndex.getValue(r.entryId)
            val values = rows[index]
            // Text columns wrap onto up to three lines instead of being cut.
            val wrapped = columns.indices.associateWith { i ->
                val v = values[columns[i]].orEmpty()
                if (isText(columns[i])) wrap(v, widths[i] - PAD / 2, text, 3) else listOf(v)
            }
            val extraLines = (wrapped.values.maxOfOrNull { it.size } ?: 1) - 1
            val noteLines = if (options.showNotes && r.note.isNotBlank()) wrap(r.note.replace('\n', ' '), usable - 12f, noteText, 3) else emptyList()
            val rowHeight = ROW_H + LINE_H * (extraLines + noteLines.size)
            if (y + rowHeight > pageH - margin) newPage()
            y += ROW_H
            columns.forEachIndexed { i, c ->
                // The date only on the first entry of each day (and again at the top of a page).
                if (c == InvoiceColumn.Date && r.date == lastDate) return@forEachIndexed
                wrapped[i]!!.forEachIndexed { n, l -> drawCell(i, l, text, y + n * LINE_H) }
            }
            lastDate = r.date
            y += LINE_H * extraLines
            noteLines.forEach { l ->
                y += LINE_H
                page.canvas.drawText(l, margin + 12f, y, noteText)
            }
        }
          if (grouped) {
            if (y + ROW_H + 4 > pageH - margin) newPage()
            y += 3
            page.canvas.drawLine(margin, y, tableRight, y, line)
            y += ROW_H
            val sub = totalsOf("Subtotal", g.worked, g.overtime, g.mileageTenths, g.amountCents)
            columns.forEachIndexed { i, c -> sub[c]?.let { drawCell(i, it, bold) } }
            y += 4
          }
        }
        fun room(rows: Int) {
            if (y + ROW_H * rows > pageH - margin) startPage()
        }
        room(2)
        y += 6
        page.canvas.drawLine(margin, y, tableRight, y, line)
        y += ROW_H
        columns.forEachIndexed { i, c -> totals[c]?.let { drawCell(i, it, bold) } }
        if (report.overtime > Duration.ZERO && InvoiceColumn.Overtime !in columns) {
            room(1); y += ROW_H
            page.canvas.drawText("Includes overtime ${report.overtime.formatHm()}", margin, y, text)
        }
        if (report.mileageTenths > 0 && InvoiceColumn.Miles !in columns) {
            room(1); y += ROW_H
            page.canvas.drawText("Includes ${formatMiles(report.mileageTenths)} miles (mileage is in the amounts)", margin, y, text)
        }

        // ---- Line items (parts, materials…), tax and the invoice total, in columns sized to the amounts.
        val extras = options.extras
        val showTax = options.showAmounts && extras.taxCents > 0
        val showAdjust = options.showAmounts && extras.adjustCents != 0L
        if (extras.items.isNotEmpty() || showTax || showAdjust) {
            val right = tableRight
            // The invoice's own time amount (an imported invoice can have entries without rates).
            val timeCents = extras.timeCents
            val grand = extras.totalCents
            val money = options.showAmounts
            fun w(values: List<String>, head: String) = maxOf(bold.measureText(head), values.maxOfOrNull { bold.measureText(it) } ?: 0f) + PAD * 2
            val amountW = if (money) w(extras.items.map { formatMoney(it.amountCents, currency) } + formatMoney(grand, currency) + formatMoney(timeCents, currency) + formatMoney(extras.adjustCents, currency), "Amount") else 0f
            val qtyW = w(extras.items.map { com.timewatch.shared.model.formatThousandths(it.quantityThousandths) }, "Qty")
            val priceW = if (money) w(extras.items.map { formatMoney(it.markedUpUnitCents, currency) }, "Price") else 0f
            val amountX = right
            val qtyX = right - amountW
            val priceX = qtyX - qtyW
            fun rightText(value: String, x: Float, paint: Paint = text) = page.canvas.drawText(value, x - paint.measureText(value), y, paint)
            // Taxed lines are marked when the tax isn't on everything.
            val mark = showTax && !(extras.taxOnTime && extras.items.all { it.taxable })
            if (extras.items.isNotEmpty()) {
                room(4)
                y += ROW_H * 1.5f
                page.canvas.drawText("Item", margin, y, bold)
                if (money) rightText("Price", priceX, bold)
                rightText("Qty", qtyX, bold)
                if (money) rightText("Amount", amountX, bold)
                page.canvas.drawLine(margin, y + 4, right, y + 4, line)
                y += 4
                extras.items.forEach { i ->
                    room(2)
                    y += ROW_H
                    val descW = (if (money) priceX - priceW else qtyX - qtyW) - margin
                    page.canvas.drawText(fit(i.description + if (mark && i.taxable) " *" else "", descW, text), margin, y, text)
                    rightText(com.timewatch.shared.model.formatThousandths(i.quantityThousandths), qtyX)
                    if (money) {
                        rightText(formatMoney(i.markedUpUnitCents, currency), priceX)
                        rightText(formatMoney(i.amountCents, currency), amountX)
                    }
                }
            }
            if (money) {
                room(5)
                y += 6
                page.canvas.drawLine(maxOf(margin, priceX - priceW - 60f), y, right, y, line)
                fun total(label: String, cents: Long, paint: Paint = text) {
                    room(1); y += ROW_H
                    rightText(label, qtyX - PAD, paint)
                    rightText(formatMoney(cents, currency), amountX, paint)
                }
                total(if (mark && extras.taxOnTime) "Time *" else "Time", timeCents)
                if (extras.items.isNotEmpty()) total("Items", extras.itemsCents)
                if (showTax) total(extras.taxLabel(), extras.taxCents)
                if (showAdjust) total(extras.adjustLabel(), extras.adjustCents)
                total("Total", grand, bold)
                if (mark) {
                    room(1); y += ROW_H
                    page.canvas.drawText("* taxed", margin, y, text)
                }
            }
        }
        doc.finishPage(page)

        try {
            file.outputStream().use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
    }

    /** Splits [value] into at most [maxLines] lines of [width]; the last one ends in "…" if cut. */
    private fun wrap(value: String, width: Float, paint: Paint, maxLines: Int): List<String> {
        if (value.isEmpty()) return listOf("")
        val out = mutableListOf<String>()
        var rest = value.trim()
        while (rest.isNotEmpty() && out.size < maxLines) {
            var n = paint.breakText(rest, true, width, null).coerceAtLeast(1)
            if (n < rest.length) rest.lastIndexOf(' ', n).takeIf { it > 0 }?.let { n = it }
            val last = out.size == maxLines - 1 && n < rest.length
            out += if (last) rest.take((n - 1).coerceAtLeast(0)) + "…" else rest.take(n).trim()
            rest = rest.drop(n).trim()
        }
        return out
    }
}
