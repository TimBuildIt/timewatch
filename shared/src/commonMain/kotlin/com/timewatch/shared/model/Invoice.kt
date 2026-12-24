package com.timewatch.shared.model

import kotlinx.datetime.LocalDate
import kotlin.time.Duration

/**
 * An invoice in the history. [worked] and [totalCents] are what it said when it was made.
 * Its entries point at it with [TimeEntry.invoiceId].
 */
data class Invoice(
    val id: String,
    val accountId: String = "",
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
    /** Added to the total to round it; [totalCents] includes it. */
    val adjustCents: Long = 0,
    /** What its payments add up to. */
    val paidCents: Long = 0,
    /** Its payments' check numbers and notes, for searching. */
    val paymentText: String = "",
) {
    /** The time part of the total, as saved. Null when the invoice has no total. */
    val timeCents: Long? get() = totalCents?.let { it - itemsCents - taxCents - adjustCents }

    /** What is still owed; 0 or less once paid in full. */
    val dueCents: Long get() = (totalCents ?: 0) - paidCents

    /** Paid something, but not all of it. */
    val partlyPaid: Boolean get() = !paid && paidCents > 0

    /** Same colors as entries: yellow while waiting for payment, green once paid. */
    val status: BillingStatus get() = if (paid) BillingStatus.Paid else BillingStatus.Invoiced
}

/** Next invoice number after [existing], e.g. INV-0007 → INV-0008. Keeps the prefix and width of the highest number. */
fun nextInvoiceNumber(existing: Collection<String>): String {
    val pattern = Regex("^(.*?)(\\d+)$")
    val best = existing.mapNotNull { n -> pattern.find(n.trim())?.let { it.groupValues[1] to it.groupValues[2] } }
        // Compared as text (longer is bigger), so a number too long for a Long still works.
        .maxWithOrNull(compareBy({ it.second.trimStart('0').length }, { it.second.trimStart('0') }))
        ?: return "INV-0001"
    val (prefix, digits) = best
    // Add one: the trailing nines turn over to zeros.
    val kept = digits.trimEnd('9')
    val zeros = "0".repeat(digits.length - kept.length)
    return prefix + (if (kept.isEmpty()) "1" else kept.dropLast(1) + (kept.last() + 1)) + zeros
}

/** A payment toward an invoice. */
data class InvoicePayment(
    val id: String,
    val invoiceId: String,
    val paidOn: LocalDate,
    val amountCents: Long,
    val checkNumber: String,
    val note: String,
)
