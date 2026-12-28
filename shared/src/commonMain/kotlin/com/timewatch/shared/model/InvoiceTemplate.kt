package com.timewatch.shared.model

import com.timewatch.shared.report.InvoiceColumn
import com.timewatch.shared.report.LogoPosition

/** A logo as PNG bytes, compared by content. */
class LogoImage(val png: ByteArray) {
    override fun equals(other: Any?) = other is LogoImage && png.contentEquals(other.png)
    override fun hashCode() = png.contentHashCode()
}

/** What one company's invoices look like: who they are from, the logo, and the columns in order (each shown or hidden). */
data class InvoiceTemplate(
    val name: String = "",
    val contact: ContactInfo = ContactInfo(),
    val logo: LogoImage? = null,
    val printLogo: Boolean = true,
    val logoPosition: LogoPosition = LogoPosition.Left,
    val columns: List<Pair<InvoiceColumn, Boolean>> = defaultColumns(),
) {
    val shownColumns: List<InvoiceColumn> get() = columns.filter { it.second }.map { it.first }

    companion object {
        fun defaultColumns(): List<Pair<InvoiceColumn, Boolean>> =
            InvoiceColumn.DEFAULT.map { it to true } + InvoiceColumn.entries.filter { it !in InvoiceColumn.DEFAULT }.map { it to false }

        /** "Date,Time,-Client,…": in order, "-" marks hidden. Columns missing from [text] (added later) are appended hidden. */
        fun parseColumns(text: String?): List<Pair<InvoiceColumn, Boolean>> {
            if (text.isNullOrBlank()) return defaultColumns()
            val read = text.split(',').mapNotNull { part ->
                val hidden = part.startsWith("-")
                InvoiceColumn.entries.firstOrNull { it.name == part.removePrefix("-") }?.let { it to !hidden }
            }.distinctBy { it.first }
            return read + InvoiceColumn.entries.filter { c -> read.none { it.first == c } }.map { it to false }
        }

        fun formatColumns(columns: List<Pair<InvoiceColumn, Boolean>>): String =
            columns.joinToString(",") { (c, shown) -> if (shown) c.name else "-${c.name}" }
    }
}
