package com.timewatch.shared.model

import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.money.parseMoneyToCents

/** A tax rate. [percentThousandths] is thousandths of a percent: 6.25% is 6250. */
data class TaxRate(val id: String, val name: String, val percentThousandths: Long, val deleted: Boolean) {
    /** "Sales tax · 6.25%" or "6.25%". */
    fun label(): String {
        val pct = formatPercent(percentThousandths)
        return if (name.isBlank()) pct else "$name · $pct"
    }
}

/** 6250 → "6.25%", 7000 → "7%". */
fun formatPercent(thousandths: Long): String {
    val whole = thousandths / 1000
    val frac = (thousandths % 1000).toString().padStart(3, '0').trimEnd('0')
    return if (frac.isEmpty()) "$whole%" else "$whole.$frac%"
}

/** "6.25", "6.25%" or "7" → thousandths of a percent. Null if invalid; blank is null too. */
fun parsePercentToThousandths(text: String): Long? = parseThousandths(text.trim().removeSuffix("%"))

/** "2", "2.5" or "0.125" → thousandths. Null if invalid or blank. */
fun parseThousandths(text: String): Long? {
    val cleaned = text.trim().replace(",", "")
    if (cleaned.isEmpty() || cleaned.count { it == '.' } > 1 || cleaned.any { !it.isDigit() && it != '.' }) return null
    val parts = cleaned.split('.')
    val whole = parts[0].ifEmpty { "0" }.toLongOrNull() ?: return null
    val fraction = parts.getOrNull(1).orEmpty()
    if (fraction.length > 3) return null
    return whole * 1000 + fraction.padEnd(3, '0').toLong()
}

/** 2500 → "2.5", 1000 → "1". */
fun formatThousandths(thousandths: Long): String = formatPercent(thousandths).removeSuffix("%")

/** A tax rate typed into the picker, e.g. "Sales 6.25" or "6.25%" → ("Sales", 6250). */
data class TaxInput(val name: String, val percentThousandths: Long) {
    companion object {
        fun parse(text: String): TaxInput? {
            val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return null
            val pct = parsePercentToThousandths(words.last()) ?: return null
            return TaxInput(words.dropLast(1).joinToString(" "), pct)
        }
    }
}

/**
 * An extra line on an invoice: parts, materials and so on.
 * Amount = quantity × unit price, plus [markupThousandths] percent, rounded to the cent.
 */
data class InvoiceItem(
    val description: String,
    val quantityThousandths: Long,
    val unitCents: Long,
    val markupThousandths: Long = 0,
    val taxable: Boolean = false,
) {
    val amountCents: Long get() = itemAmount(quantityThousandths, unitCents, markupThousandths)

    /** Unit price with the markup, for showing on the invoice. */
    val markedUpUnitCents: Long get() = unitCents + roundDiv(unitCents * markupThousandths, 100_000)
}

/** Rounds [a] / [b] half away from zero ([b] > 0). */
internal fun roundDiv(a: Long, b: Long): Long = if (a >= 0) (a + b / 2) / b else -((-a + b / 2) / b)

fun itemAmount(quantityThousandths: Long, unitCents: Long, markupThousandths: Long): Long {
    val base = roundDiv(quantityThousandths * unitCents, 1000)
    return base + roundDiv(base * markupThousandths, 100_000)
}

/** Tax on [taxableCents] at [percentThousandths]. */
fun taxAmount(taxableCents: Long, percentThousandths: Long): Long = roundDiv(taxableCents * percentThousandths, 100_000)

/** What the line items and tax add to an invoice. */
data class InvoiceExtras(
    val items: List<InvoiceItem> = emptyList(),
    val taxRateId: String? = null,
    val taxName: String = "",
    val taxPercentThousandths: Long? = null,
    /** Tax also applies to the time worked ([timeCents]), not only to the items ticked taxable. */
    val taxOnTime: Boolean = false,
    /** The time worked on the invoice, taxed when [taxOnTime]. */
    val timeCents: Long = 0,
    /** Added to the total to round it (negative takes off). */
    val adjustCents: Long = 0,
) {
    val itemsCents: Long get() = items.sumOf { it.amountCents }
    val taxableCents: Long get() = items.filter { it.taxable }.sumOf { it.amountCents } + if (taxOnTime) timeCents else 0
    val taxCents: Long get() = taxPercentThousandths?.let { taxAmount(taxableCents, it) } ?: 0
    val isEmpty: Boolean get() = items.isEmpty() && taxCents == 0L && adjustCents == 0L

    /** Time, items, tax and the adjustment. */
    val totalCents: Long get() = timeCents + itemsCents + taxCents + adjustCents

    /** Time, items and tax: what the discount is taken off. */
    val beforeAdjustCents: Long get() = timeCents + itemsCents + taxCents

    /** The adjustment as a discount, in thousandths of a percent (negative when it adds). Null when there is nothing to take it off. */
    val discountThousandths: Long? get() = beforeAdjustCents.takeIf { it > 0 }?.let { roundDiv(-adjustCents * 100_000, it) }

    /** "Discount 10%" (to the hundredth of a percent) for a discount, "Adjustment" when it adds. */
    fun adjustLabel(): String {
        val pct = discountThousandths
        return if (adjustCents < 0 && pct != null) "Discount ${formatPercent(roundDiv(pct, 10) * 10)}" else if (adjustCents < 0) "Discount" else "Adjustment"
    }

    /** "Sales tax 6.25%" for the invoice's tax line. */
    fun taxLabel(): String = listOf(taxName.ifBlank { "Tax" }, taxPercentThousandths?.let(::formatPercent).orEmpty())
        .filter { it.isNotEmpty() }.joinToString(" ")

    fun describe(currency: String): String = buildString {
        append("${items.size} item${if (items.size == 1) "" else "s"} ${formatMoney(itemsCents, currency)}")
        if (taxCents > 0) append(" · tax ${formatMoney(taxCents, currency)}")
        if (adjustCents != 0L) append(" · ${adjustLabel().lowercase()} ${formatMoney(adjustCents, currency)}")
    }
}

/** Parses a price like "12.50" into cents (re-exported for the item editor). */
fun parseUnitPrice(text: String): Long? = parseMoneyToCents(text)
