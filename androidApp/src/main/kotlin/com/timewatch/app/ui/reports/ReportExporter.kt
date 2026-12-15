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
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.model.formatMiles
import com.timewatch.shared.report.CsvExporter
import com.timewatch.shared.report.ExportOptions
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

/** Paginated A4 timesheet drawn with the platform PDF API (no extra dependencies). */
private object TimesheetPdf {
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 40f
    private const val ROW_H = 16f

    private enum class Align { Left, Right }
    private class Column(val title: String, val width: Float, val align: Align = Align.Left)

    fun write(report: TimeReport, currency: String, options: ExportOptions, file: File) {
        val title = Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val text = Paint().apply { textSize = 9f; isAntiAlias = true }
        val bold = Paint(text).apply { typeface = Typeface.DEFAULT_BOLD }
        val line = Paint().apply { strokeWidth = 0.5f }

        // Fixed columns first; Work (and Note) share what is left of the page width.
        val timeW = if (Fmt.hour24) 44f else 54f
        val fixed = buildList {
            add(Column("Date", 62f))
            add(Column("Start", timeW))
            add(Column("End", timeW))
            add(Column("Worked", 40f, Align.Right))
            add(Column("Hours", 38f, Align.Right))
            if (options.showAmounts) add(Column("Amount", 62f, Align.Right))
        }
        val free = PAGE_W - 2 * MARGIN - fixed.sumOf { it.width.toDouble() }.toFloat()
        val work = Column("Work", if (options.showNotes) free * 0.55f else free)
        val note = Column("Note", free * 0.45f)
        val columns = buildList {
            addAll(fixed.take(3))
            add(work)
            if (options.showNotes) add(note)
            addAll(fixed.drop(3))
        }
        val xs = columns.runningFold(MARGIN) { x, c -> x + c.width }

        val doc = PdfDocument()
        var pageNo = 0
        lateinit var page: PdfDocument.Page
        var y = 0f

        fun fit(value: String, width: Float, paint: Paint): String {
            val n = paint.breakText(value, true, width, null)
            return if (n < value.length) value.take((n - 1).coerceAtLeast(0)) + "…" else value
        }

        fun cell(i: Int, value: String, paint: Paint = text) {
            val c = columns[i]
            val v = fit(value, c.width - 6, paint)
            if (c.align == Align.Right) {
                page.canvas.drawText(v, xs[i] + c.width - 6 - paint.measureText(v), y, paint)
            } else {
                page.canvas.drawText(v, xs[i], y, paint)
            }
        }

        fun cell(col: Column, value: String, paint: Paint = text) = cell(columns.indexOf(col), value, paint)
        fun named(name: String) = columns.first { it.title == name }

        fun header() {
            y += ROW_H
            columns.forEachIndexed { i, c -> cell(i, c.title, bold) }
            page.canvas.drawLine(MARGIN, y + 4, PAGE_W - MARGIN, y + 4, line)
            y += 4
        }

        fun newPage() {
            if (pageNo > 0) doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            y = MARGIN
            if (pageNo == 1) {
                y += 18
                page.canvas.drawText(report.invoiceNumber?.let { "Invoice $it" } ?: "Timesheet", MARGIN, y, title)
                y += 18
                report.clientName?.let {
                    page.canvas.drawText("Client: $it", MARGIN, y, bold)
                    y += 14
                }
                page.canvas.drawText("${Fmt.date(report.from)} – ${Fmt.date(report.to)}", MARGIN, y, text)
                y += 14
                val generated = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
                page.canvas.drawText("Generated ${Fmt.date(generated.date)} ${Fmt.time(generated.time)}", MARGIN, y, text)
                y += 10
            }
            header()
        }

        newPage()
        report.rows.forEach { r ->
            if (y + ROW_H > PAGE_H - MARGIN - ROW_H * 3) newPage()
            y += ROW_H
            val end = r.end?.let { if (it.date == r.start.date) Fmt.time(it.time) else "${Fmt.monthDay(it.date)} ${Fmt.time(it.time)}" } ?: "running"
            cell(named("Date"), Fmt.dayShort(r.date))
            cell(named("Start"), Fmt.time(r.start.time))
            cell(named("End"), end)
            val miles = if (r.mileageTenths > 0) "${formatMiles(r.mileageTenths)} mi" else ""
            cell(work, listOf(r.client, r.project, r.task, miles).filter { it.isNotBlank() }.joinToString(" · "))
            if (options.showNotes) cell(note, r.note.replace('\n', ' '))
            cell(named("Worked"), r.worked.formatHm())
            cell(named("Hours"), r.worked.formatDecimalHours())
            if (options.showAmounts) r.amountCents?.let { cell(named("Amount"), formatMoney(it, currency)) }
        }
        y += 6
        page.canvas.drawLine(MARGIN, y, PAGE_W - MARGIN, y, line)
        y += ROW_H
        cell(named("Date"), "Total", bold)
        cell(named("Worked"), report.total.formatHm(), bold)
        cell(named("Hours"), report.total.formatDecimalHours(), bold)
        if (options.showAmounts) report.totalAmountCents?.let { cell(named("Amount"), formatMoney(it, currency), bold) }
        if (report.overtime > Duration.ZERO) {
            y += ROW_H
            page.canvas.drawText("Includes overtime ${report.overtime.formatHm()} (${report.overtime.formatDecimalHours()} h)", MARGIN, y, text)
        }
        if (report.mileageTenths > 0) {
            y += ROW_H
            page.canvas.drawText("Includes ${formatMiles(report.mileageTenths)} miles (mileage is in the amounts)", MARGIN, y, text)
        }

        // Line items (parts, materials…), tax and the invoice total.
        val extras = options.extras
        if (extras.items.isNotEmpty() || extras.taxCents > 0) {
            val right = PAGE_W - MARGIN
            val amountX = right
            val unitX = right - 80f
            val qtyX = right - 160f
            fun rightText(value: String, x: Float, paint: Paint = text) = page.canvas.drawText(value, x - paint.measureText(value), y, paint)
            fun room(rows: Int) { if (y + ROW_H * rows > PAGE_H - MARGIN) { doc.finishPage(page); pageNo++; page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create()); y = MARGIN } }
            room(4)
            y += ROW_H * 1.5f
            page.canvas.drawText("Items", MARGIN, y, bold)
            rightText("Qty", qtyX, bold)
            if (options.showAmounts) {
                rightText("Unit price", unitX, bold)
                rightText("Amount", amountX, bold)
            }
            page.canvas.drawLine(MARGIN, y + 4, right, y + 4, line)
            y += 4
            extras.items.forEach { i ->
                room(2)
                y += ROW_H
                page.canvas.drawText(fit(i.description + if (i.taxable) " *" else "", qtyX - MARGIN - 40f, text), MARGIN, y, text)
                rightText(com.timewatch.shared.model.formatThousandths(i.quantityThousandths), qtyX)
                if (options.showAmounts) {
                    rightText(formatMoney(i.markedUpUnitCents, currency), unitX)
                    rightText(formatMoney(i.amountCents, currency), amountX)
                }
            }
            if (options.showAmounts) {
                y += 6
                page.canvas.drawLine(qtyX - 60f, y, right, y, line)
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
}
