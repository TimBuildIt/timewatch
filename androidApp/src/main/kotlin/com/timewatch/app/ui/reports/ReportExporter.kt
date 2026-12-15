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
            val file = File(reportsDir(context), "${baseName(report)}.csv")
            // BOM so Excel opens the file as UTF-8.
            file.writeText("﻿" + CsvExporter.toCsv(report, currency, options))
            file to "text/csv"
        }

    fun sharePdf(context: Context, report: TimeReport, currency: String, options: ExportOptions, onError: (String) -> Unit) =
        export(context, onError) {
            val file = File(reportsDir(context), "${baseName(report)}.pdf")
            TimesheetPdf.write(report, currency, options, file)
            file to "application/pdf"
        }

    /** Opens the Android print dialog for the report as a PDF. [context] must be an Activity. */
    fun print(context: Context, report: TimeReport, currency: String, options: ExportOptions, onError: (String) -> Unit) {
        try {
            val file = File(reportsDir(context), "${baseName(report)}.pdf")
            TimesheetPdf.write(report, currency, options, file)
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
            printManager.print(file.nameWithoutExtension, PdfFileAdapter(file), null)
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

    private fun baseName(report: TimeReport): String {
        val client = report.clientName?.let { "_" + it.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-') }.orEmpty()
        report.invoiceNumber?.let { return "invoice_" + it.replace(Regex("[^A-Za-z0-9-]+"), "-") + client }
        return "timesheet${client}_${report.from}_${report.to}"
    }
}

/** Hands an existing PDF file to the print framework. */
private class PdfFileAdapter(private val file: File) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, cancel: CancellationSignal?,
        callback: LayoutResultCallback, extras: Bundle?,
    ) {
        if (cancel?.isCanceled == true) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build()
        callback.onLayoutFinished(info, oldAttributes != newAttributes)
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

/** Paginated A4 invoice / timesheet drawn with the platform PDF API (no extra dependencies). */
private object TimesheetPdf {
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 40f
    private const val ROW_H = 15f

    private enum class Align { Left, Right }

    /** [width] null = shares what is left of the page with the other flexible columns. */
    private class Col(val kind: InvoiceColumn, val width: Float?, val align: Align = Align.Left, val weight: Float = 1f)

    private fun columnFor(c: InvoiceColumn, timeW: Float) = when (c) {
        InvoiceColumn.Date -> Col(c, 56f)
        InvoiceColumn.Time -> Col(c, timeW)
        InvoiceColumn.Client -> Col(c, null, weight = 1f)
        InvoiceColumn.Project -> Col(c, null, weight = 1.2f)
        InvoiceColumn.Task -> Col(c, null, weight = 1f)
        InvoiceColumn.Rate -> Col(c, 46f, Align.Right)
        InvoiceColumn.Hours -> Col(c, 40f, Align.Right)
        InvoiceColumn.Break -> Col(c, 36f, Align.Right)
        InvoiceColumn.Overtime -> Col(c, 46f, Align.Right)
        InvoiceColumn.Miles -> Col(c, 34f, Align.Right)
        InvoiceColumn.DecimalHours -> Col(c, 40f, Align.Right)
        InvoiceColumn.Status -> Col(c, 48f)
        InvoiceColumn.Amount -> Col(c, 58f, Align.Right)
    }

    fun write(report: TimeReport, currency: String, options: ExportOptions, file: File) {
        val title = Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val text = Paint().apply { textSize = 9f; isAntiAlias = true }
        val bold = Paint(text).apply { typeface = Typeface.DEFAULT_BOLD }
        val noteText = Paint(text).apply { textSize = 8f; color = Color.rgb(90, 90, 90) }
        val line = Paint().apply { strokeWidth = 0.5f }

        // "08:15 – 17:30", or "22:15 – 02:00 (17)" when it ends on another day.
        val timeW = if (Fmt.hour24) 82f else 104f
        val chosen = options.shownColumns.ifEmpty { listOf(InvoiceColumn.Date, InvoiceColumn.Hours) }.map { columnFor(it, timeW) }
        val fixed = chosen.sumOf { (it.width ?: 0f).toDouble() }.toFloat()
        val free = (PAGE_W - 2 * MARGIN - fixed).coerceAtLeast(0f)
        val weights = chosen.filter { it.width == null }.sumOf { it.weight.toDouble() }.toFloat()
        val widths = chosen.map { it.width ?: if (weights > 0) free * it.weight / weights else 0f }
        val xs = widths.runningFold(MARGIN) { x, w -> x + w }
        val tableRight = xs.last()

        val doc = PdfDocument()
        var pageNo = 0
        lateinit var page: PdfDocument.Page
        var y = 0f

        fun fit(value: String, width: Float, paint: Paint): String {
            if (width <= 0) return ""
            val n = paint.breakText(value, true, width, null)
            return if (n < value.length) value.take((n - 1).coerceAtLeast(0)) + "…" else value
        }

        fun cell(i: Int, value: String, paint: Paint = text) {
            val v = fit(value, widths[i] - 5, paint)
            if (chosen[i].align == Align.Right) page.canvas.drawText(v, xs[i] + widths[i] - 5 - paint.measureText(v), y, paint)
            else page.canvas.drawText(v, xs[i], y, paint)
        }

        fun cell(kind: InvoiceColumn, value: String, paint: Paint = text) {
            val i = chosen.indexOfFirst { it.kind == kind }
            if (i >= 0) cell(i, value, paint)
        }

        fun header() {
            y += ROW_H
            chosen.forEachIndexed { i, c -> cell(i, if (c.kind == InvoiceColumn.DecimalHours) "Hours" else c.kind.label, bold) }
            page.canvas.drawLine(MARGIN, y + 4, tableRight, y + 4, line)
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

        fun newPage() {
            if (pageNo > 0) doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            y = MARGIN
            if (pageNo == 1) {
                val h = options.header
                val right = PAGE_W - MARGIN
                val name = Paint(bold).apply { textSize = 12f }
                // Your details, right-aligned at the top right.
                val detailLines = buildList {
                    if (h.businessName.isNotBlank()) add(h.businessName to name)
                    listOf(h.business.address, formatPhone(h.business.phone), h.business.email).filter { it.isNotBlank() }
                        .flatMap { it.lines() }.filter { it.isNotBlank() }.forEach { add(it to text) }
                }
                val maxText = 220f
                val textW = detailLines.maxOfOrNull { (l, p) -> minOf(p.measureText(l), maxText) } ?: 0f
                val textH = detailLines.sumOf { (_, p) -> if (p === name) 15.0 else 12.0 }.toFloat()
                val logo = h.logoPath?.let(android.graphics.BitmapFactory::decodeFile)
                val logoSize = logo?.let { bmp ->
                    val scale = minOf(60f / bmp.height, 140f / bmp.width)
                    android.graphics.PointF(bmp.width * scale, bmp.height * scale)
                }
                val gap = 10f
                var textRight = right
                var textTop = MARGIN
                var logoRect: android.graphics.RectF? = null
                if (logo != null && logoSize != null) {
                    val (lw, lh) = logoSize.x to logoSize.y
                    logoRect = when {
                        detailLines.isEmpty() -> android.graphics.RectF(right - lw, MARGIN, right, MARGIN + lh)
                        h.logoPosition == LogoPosition.Above -> android.graphics.RectF(right - lw, MARGIN, right, MARGIN + lh).also { textTop = it.bottom + 6f }
                        h.logoPosition == LogoPosition.Right -> android.graphics.RectF(right - lw, MARGIN, right, MARGIN + lh).also { textRight = it.left - gap }
                        else -> android.graphics.RectF(right - textW - gap - lw, MARGIN, right - textW - gap, MARGIN + lh)
                    }
                    page.canvas.drawBitmap(logo, null, logoRect, Paint().apply { isFilterBitmap = true })
                }
                var ty = textTop
                detailLines.forEach { (l, p) ->
                    ty += if (p === name) 15f else 12f
                    val v = fit(l, maxText, p)
                    page.canvas.drawText(v, textRight - p.measureText(v), ty, p)
                }
                val rightBottom = maxOf(if (detailLines.isEmpty()) MARGIN else textTop + textH, logoRect?.bottom ?: MARGIN)

                // Invoice number, bill-to and dates on the left.
                val leftWidth = (logoRect?.left?.let { minOf(it, textRight - textW) } ?: (textRight - textW)) - MARGIN - gap
                var ly = MARGIN + 18f
                page.canvas.drawText(report.invoiceNumber?.let { "Invoice $it" } ?: "Timesheet", MARGIN, ly, title)
                ly += 8f
                report.clientName?.let {
                    ly += 14f
                    page.canvas.drawText(fit("Bill to: $it", leftWidth, bold), MARGIN, ly, bold)
                    ly = lines(listOf(h.billTo.address, formatPhone(h.billTo.phone), h.billTo.email), MARGIN, ly, text, leftWidth)
                }
                ly += 14f
                page.canvas.drawText("${Fmt.date(report.from)} – ${Fmt.date(report.to)}", MARGIN, ly, text)
                ly += 12f
                val created = h.created ?: Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
                page.canvas.drawText("Created ${Fmt.date(created)}", MARGIN, ly, text)
                y = maxOf(ly, rightBottom) + 10f
            }
            header()
        }

        newPage()
        report.rows.forEach { r ->
            val noteLines = if (options.showNotes && r.note.isNotBlank()) wrap(r.note.replace('\n', ' '), tableRight - MARGIN - 12f, noteText, 3) else emptyList()
            if (y + ROW_H * (1 + noteLines.size) > PAGE_H - MARGIN - ROW_H * 2) newPage()
            y += ROW_H
            val end = r.end?.let { if (it.date == r.start.date) Fmt.time(it.time) else "${Fmt.time(it.time)} (${it.date.dayOfMonth})" } ?: "running"
            cell(InvoiceColumn.Date, Fmt.dayShort(r.date))
            cell(InvoiceColumn.Time, "${Fmt.time(r.start.time)} – $end")
            cell(InvoiceColumn.Client, r.client)
            cell(InvoiceColumn.Project, r.project)
            cell(InvoiceColumn.Task, r.task)
            cell(InvoiceColumn.Rate, r.hourlyRateCents?.let { formatMoney(it, currency) }.orEmpty())
            cell(InvoiceColumn.Hours, r.worked.formatHm())
            cell(InvoiceColumn.Break, if (r.breaks > Duration.ZERO) r.breaks.formatHm() else "")
            cell(InvoiceColumn.Overtime, if (r.overtime > Duration.ZERO) r.overtime.formatHm() else "")
            cell(InvoiceColumn.Miles, if (r.mileageTenths > 0) formatMiles(r.mileageTenths) else "")
            cell(InvoiceColumn.DecimalHours, r.worked.formatDecimalHours())
            cell(InvoiceColumn.Status, r.billingStatus.label)
            cell(InvoiceColumn.Amount, r.amountCents?.let { formatMoney(it, currency) }.orEmpty())
            noteLines.forEach { l ->
                y += 11f
                page.canvas.drawText(l, MARGIN + 12f, y, noteText)
            }
        }
        y += 6
        page.canvas.drawLine(MARGIN, y, tableRight, y, line)
        y += ROW_H
        cell(0, "Total", bold)
        cell(InvoiceColumn.Hours, report.total.formatHm(), bold)
        cell(InvoiceColumn.DecimalHours, report.total.formatDecimalHours(), bold)
        cell(InvoiceColumn.Overtime, if (report.overtime > Duration.ZERO) report.overtime.formatHm() else "", bold)
        cell(InvoiceColumn.Miles, if (report.mileageTenths > 0) formatMiles(report.mileageTenths) else "", bold)
        if (options.showAmounts) report.totalAmountCents?.let { cell(InvoiceColumn.Amount, formatMoney(it, currency), bold) }
        if (report.overtime > Duration.ZERO && InvoiceColumn.Overtime !in options.shownColumns) {
            y += ROW_H
            page.canvas.drawText("Includes overtime ${report.overtime.formatHm()}", MARGIN, y, text)
        }
        if (report.mileageTenths > 0 && InvoiceColumn.Miles !in options.shownColumns) {
            y += ROW_H
            page.canvas.drawText("Includes ${formatMiles(report.mileageTenths)} miles (mileage is in the amounts)", MARGIN, y, text)
        }

        // Line items (parts, materials…), tax and the invoice total.
        val extras = options.extras
        if (extras.items.isNotEmpty() || extras.taxCents > 0) {
            val right = PAGE_W - MARGIN
            // Same size and spacing as the time entries: Item · Price · Qty · Amount.
            val amountX = right
            val qtyX = if (options.showAmounts) right - 70f else right
            val unitX = right - 110f
            fun rightText(value: String, x: Float, paint: Paint = text) = page.canvas.drawText(value, x - paint.measureText(value), y, paint)
            fun room(rows: Int) {
                if (y + ROW_H * rows > PAGE_H - MARGIN) {
                    doc.finishPage(page); pageNo++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create()); y = MARGIN
                }
            }
            room(4)
            y += ROW_H * 1.5f
            page.canvas.drawText("Item", MARGIN, y, bold)
            if (options.showAmounts) rightText("Price", unitX, bold)
            rightText("Qty", qtyX, bold)
            if (options.showAmounts) rightText("Amount", amountX, bold)
            page.canvas.drawLine(MARGIN, y + 4, right, y + 4, line)
            y += 4
            extras.items.forEach { i ->
                room(2)
                y += ROW_H
                page.canvas.drawText(fit(i.description + if (i.taxable) " *" else "", (if (options.showAmounts) unitX - 60f else qtyX - 40f) - MARGIN, text), MARGIN, y, text)
                rightText(com.timewatch.shared.model.formatThousandths(i.quantityThousandths), qtyX)
                if (options.showAmounts) {
                    rightText(formatMoney(i.markedUpUnitCents, currency), unitX)
                    rightText(formatMoney(i.amountCents, currency), amountX)
                }
            }
            if (options.showAmounts) {
                y += 6
                page.canvas.drawLine(unitX - 60f, y, right, y, line)
                fun total(label: String, cents: Long, paint: Paint = text) { room(1); y += ROW_H; rightText(label, unitX, paint); rightText(formatMoney(cents, currency), amountX, paint) }
                total("Time", report.totalAmountCents ?: 0)
                total("Items", extras.itemsCents)
                if (extras.taxCents > 0) total(extras.taxLabel(), extras.taxCents)
                total("Total", (report.totalAmountCents ?: 0) + extras.itemsCents + extras.taxCents, bold)
                if (extras.items.any { it.taxable } && extras.taxCents > 0) {
                    y += ROW_H
                    page.canvas.drawText("* taxable", MARGIN, y, text)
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
        val out = mutableListOf<String>()
        var rest = value.trim()
        while (rest.isNotEmpty() && out.size < maxLines) {
            var n = paint.breakText(rest, true, width, null)
            if (n < rest.length) rest.lastIndexOf(' ', n).takeIf { it > 0 }?.let { n = it }
            val last = out.size == maxLines - 1 && n < rest.length
            out += if (last) rest.take((n - 1).coerceAtLeast(0)) + "…" else rest.take(n).trim()
            rest = rest.drop(n).trim()
        }
        return out
    }
}
