package com.timewatch.app.ui.reports

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.util.Log
import androidx.core.content.FileProvider
import com.timewatch.app.ui.Fmt
import com.timewatch.shared.report.CsvExporter
import com.timewatch.shared.report.TimeReport
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.io.File
import java.io.IOException

/** Writes a report to a file in the app cache and opens the Android share sheet for it. */
object ReportExporter {

    fun shareCsv(context: Context, report: TimeReport, onError: (String) -> Unit) = export(context, onError) {
        val file = File(reportsDir(context), "${baseName(report)}.csv")
        // BOM so Excel opens the file as UTF-8.
        file.writeText("﻿" + CsvExporter.toCsv(report))
        file to "text/csv"
    }

    fun sharePdf(context: Context, report: TimeReport, onError: (String) -> Unit) = export(context, onError) {
        val file = File(reportsDir(context), "${baseName(report)}.pdf")
        TimesheetPdf.write(report, file)
        file to "application/pdf"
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

    private fun baseName(report: TimeReport) = "timesheet_${report.from}_${report.to}"
}

/** Paginated A4 timesheet drawn with the platform PDF API (no extra dependencies). */
private object TimesheetPdf {
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 40f
    private const val ROW_H = 16f
    private val columns = floatArrayOf(40f, 135f, 195f, 265f, 320f, 375f, 430f)
    private val headers = listOf("Date", "Start", "End", "Break", "Worked", "Hours", "Note")

    fun write(report: TimeReport, file: File) {
        val title = Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val text = Paint().apply { textSize = 9.5f; isAntiAlias = true }
        val bold = Paint(text).apply { typeface = Typeface.DEFAULT_BOLD }
        val line = Paint().apply { strokeWidth = 0.5f }

        val doc = PdfDocument()
        var pageNo = 0
        lateinit var page: PdfDocument.Page
        var y = 0f

        fun header() {
            y += ROW_H
            headers.forEachIndexed { i, h -> page.canvas.drawText(h, columns[i], y, bold) }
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
                page.canvas.drawText("Timesheet", MARGIN, y, title)
                y += 18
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
            if (y + ROW_H > PAGE_H - MARGIN - ROW_H * 2) newPage()
            y += ROW_H
            val end = r.end?.let { if (it.date == r.date) Fmt.time(it.time) else "${Fmt.monthDay(it.date)} ${Fmt.time(it.time)}" } ?: "running"
            val cells = listOf(
                Fmt.dayShort(r.date), Fmt.time(r.start.time), end,
                r.breaks.formatHm(), r.worked.formatHm(), r.worked.formatDecimalHours(),
            )
            cells.forEachIndexed { i, c -> page.canvas.drawText(c, columns[i], y, text) }
            val noteWidth = PAGE_W - MARGIN - columns[6]
            val note = r.note.replace('\n', ' ')
            val fit = text.breakText(note, true, noteWidth, null)
            page.canvas.drawText(if (fit < note.length) note.take((fit - 1).coerceAtLeast(0)) + "…" else note, columns[6], y, text)
        }
        y += 6
        page.canvas.drawLine(MARGIN, y, PAGE_W - MARGIN, y, line)
        y += ROW_H
        page.canvas.drawText("Total", columns[0], y, bold)
        page.canvas.drawText(report.total.formatHm(), columns[4], y, bold)
        page.canvas.drawText(report.total.formatDecimalHours(), columns[5], y, bold)
        doc.finishPage(page)

        try {
            file.outputStream().use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
    }
}
