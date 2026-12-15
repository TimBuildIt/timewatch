package com.timewatch.shared.model

import kotlinx.datetime.LocalDate
import kotlin.time.Duration

/**
 * An invoice in the history. [worked] and [totalCents] are what it said when it was made.
 * Its entries point at it with [TimeEntry.invoiceId].
 */
data class Invoice(
    val id: String,
    val clientId: String?,
    val number: String,
    val issuedOn: LocalDate,
    val periodFrom: LocalDate?,
    val periodTo: LocalDate?,
    val worked: Duration,
    val totalCents: Long?,
    val paid: Boolean,
    val showAmounts: Boolean,
    val showNotes: Boolean,
    val note: String,
    /** How it was paid (blank when not given). */
    val checkNumber: String = "",
    val paidNote: String = "",
    val paidOn: LocalDate? = null,
    /** Extra line items and tax; [totalCents] includes both. */
    val itemsCents: Long = 0,
    val taxRateId: String? = null,
    val taxPercentThousandths: Long? = null,
    val taxCents: Long = 0,
    /** The tax also applied to the time worked. */
    val taxOnTime: Boolean = false,
    /** How its PDF splits the entries into sections. */
    val groupBy: com.timewatch.shared.report.ReportGrouping = com.timewatch.shared.report.ReportGrouping.None,
) {
    /** Same colors as entries: yellow while waiting for payment, green once paid. */
    val status: BillingStatus get() = if (paid) BillingStatus.Paid else BillingStatus.Invoiced
}

/** Next invoice number after [existing], e.g. INV-0007 → INV-0008. Keeps the prefix and width of the highest number. */
fun nextInvoiceNumber(existing: Collection<String>): String {
    val pattern = Regex("^(.*?)(\\d+)$")
    val best = existing.mapNotNull { n -> pattern.find(n.trim())?.let { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[2].toLong()) } }
        .maxByOrNull { it.third }
        ?: return "INV-0001"
    val (prefix, digits, value) = best
    return prefix + (value + 1).toString().padStart(digits.length, '0')
}
