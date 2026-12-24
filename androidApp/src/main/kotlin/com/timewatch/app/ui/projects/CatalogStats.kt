package com.timewatch.app.ui.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.TimewatchApp
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.components.color
import com.timewatch.app.ui.rememberNow
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.Invoice
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.formatMiles
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.pay.Timesheet
import com.timewatch.shared.time.TimeRange
import com.timewatch.shared.time.formatHoursMinutes
import kotlinx.datetime.Instant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

/**
 * Totals of a client, project or task over all recorded time. Dollars include mileage.
 * Paid = paid work; unpaid = everything else (invoiced or not). Invoices are those holding any of
 * its entries (for a client, also invoices made out to it).
 */
data class ItemStats(
    val entries: Int,
    val worked: Duration,
    val amountCents: Long,
    val paidCents: Long,
    val unpaidCents: Long,
    val invoicesPaid: Int,
    val invoicesUnpaid: Int,
    val mileageTenths: Int,
    val mileageCents: Long,
) {
    val invoices: Int get() = invoicesPaid + invoicesUnpaid

    /** Money per hour worked (overtime included, mileage left out), or null without time. */
    val effectiveHourlyCents: Long?
        get() = (amountCents - mileageCents).takeIf { worked.inWholeSeconds > 0 && amountCents > 0 }
            ?.let { it * 3600 / worked.inWholeSeconds }

    companion object {
        val EMPTY = ItemStats(0, Duration.ZERO, 0, 0, 0, 0, 0, 0, 0)

        /**
         * With [useInvoiceTotals] (clients), work on an invoice counts at the invoice's total, as billed;
         * work not on an invoice counts at its own amount. Projects and tasks share invoices, so they
         * always use their entries' amounts.
         */
        fun of(
            list: List<TimeEntry>,
            sheet: Timesheet,
            invoices: Map<String, Invoice>,
            extraInvoices: List<Invoice> = emptyList(),
            useInvoiceTotals: Boolean = false,
        ): ItemStats {
            fun amount(e: TimeEntry) = sheet.entryAmount(e.id) ?: 0
            val linked = (list.mapNotNull { it.invoiceId?.let(invoices::get) } + extraInvoices).distinctBy { it.id }
            val paid: Long
            val unpaid: Long
            if (useInvoiceTotals) {
                val onInvoice = list.filter { it.invoiceId != null && it.invoiceId in invoices }
                val loose = list - onInvoice.toSet()
                fun invoiceTotal(inv: Invoice) = inv.totalCents ?: onInvoice.filter { it.invoiceId == inv.id }.sumOf(::amount)
                // What has been paid toward an invoice counts as paid, even while some is still owed.
                fun partPaid(inv: Invoice) = minOf(inv.paidCents, invoiceTotal(inv)).coerceAtLeast(0)
                paid = linked.sumOf { if (it.paid) invoiceTotal(it) else partPaid(it) } + loose.filter { it.billingStatus == BillingStatus.Paid }.sumOf(::amount)
                unpaid = linked.filter { !it.paid }.sumOf { invoiceTotal(it) - partPaid(it) } + loose.filter { it.billingStatus != BillingStatus.Paid }.sumOf(::amount)
            } else {
                paid = list.filter { it.billingStatus == BillingStatus.Paid }.sumOf(::amount)
                unpaid = list.filter { it.billingStatus != BillingStatus.Paid }.sumOf(::amount)
            }
            return ItemStats(
                entries = list.size,
                worked = list.fold(Duration.ZERO) { t, e -> t + sheet.entryWorked(e.id) },
                amountCents = paid + unpaid,
                paidCents = paid,
                unpaidCents = unpaid,
                invoicesPaid = linked.count { it.paid },
                invoicesUnpaid = linked.count { !it.paid },
                mileageTenths = list.sumOf { it.mileageTenths },
                mileageCents = list.sumOf { it.mileageCents ?: 0 },
            )
        }
    }
}

/** Stats per client, project and task (null keys = entries without one). */
data class CatalogStats(
    val byClient: Map<String?, ItemStats> = emptyMap(),
    val byProject: Map<String?, ItemStats> = emptyMap(),
    val byTask: Map<String?, ItemStats> = emptyMap(),
)

private val ALL_TIME = TimeRange(Instant.parse("1970-01-01T00:00:00Z"), Instant.parse("2200-01-01T00:00:00Z"))

/**
 * With [yearToDate], only this year's work and invoices count, plus anything from earlier years that is
 * still unpaid (so money owed never drops out of view).
 */
@Composable
fun rememberCatalogStats(vm: EntriesViewModel, catalog: Catalog, yearToDate: Boolean = false): CatalogStats {
    val container = (LocalContext.current.applicationContext as TimewatchApp).container
    val entries by remember { vm.observeWorking(ALL_TIME) }.collectAsStateWithLifecycle(emptyList())
    val invoices by remember { container.workingInvoices() }.collectAsStateWithLifecycle(emptyList())
    val now by rememberNow()
    return remember(entries, invoices, catalog, now, yearToDate) {
        // Overtime is worked out over all the work; the year filter only picks what is counted.
        val sheet = vm.timesheet(entries, now, catalog)
        val byId = invoices.associateBy { it.id }
        val tz = kotlinx.datetime.TimeZone.currentSystemDefault()
        val year = now.toLocalDateTime(tz).year
        val entries = if (!yearToDate) entries else entries.filter {
            it.billingStatus != BillingStatus.Paid || it.start.toLocalDateTime(tz).year == year
        }
        val invoices = if (!yearToDate) invoices else invoices.filter { !it.paid || it.issuedOn.year == year }
        CatalogStats(
            byClient = entries.groupBy { it.work.clientId }.mapValues { (clientId, list) ->
                ItemStats.of(list, sheet, byId, invoices.filter { it.clientId != null && it.clientId == clientId }, useInvoiceTotals = true)
            },
            byProject = entries.groupBy { it.work.projectId }.mapValues { (_, list) -> ItemStats.of(list, sheet, byId) },
            byTask = entries.groupBy { it.work.taskId }.mapValues { (_, list) -> ItemStats.of(list, sheet, byId) },
        )
    }
}

val HOURS_COLUMN: Dp = 84.dp
val MONEY_COLUMN: Dp = 112.dp

/**
 * The two right-hand columns of a client/project/task row:
 * ```
 * total hours     n paid · $paid (green)
 * total dollars   n unpaid · $unpaid (red)
 * ```
 */
@Composable
fun StatsColumns(stats: ItemStats, currency: String) {
    val small = MaterialTheme.typography.bodySmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.width(HOURS_COLUMN), horizontalAlignment = Alignment.End) {
        Text(stats.worked.formatHoursMinutes(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(formatMoney(stats.amountCents, currency), style = small, color = muted, maxLines = 1)
    }
    Column(Modifier.width(MONEY_COLUMN).padding(start = 8.dp), horizontalAlignment = Alignment.End) {
        Text(
            "${stats.invoicesPaid} · ${formatMoney(stats.paidCents, currency)}",
            style = MaterialTheme.typography.bodyMedium,
            color = if (stats.paidCents > 0 || stats.invoicesPaid > 0) BillingStatus.Paid.color() else muted,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.End,
        )
        Text(
            "${stats.invoicesUnpaid} · ${formatMoney(stats.unpaidCents, currency)}",
            style = small,
            color = if (stats.unpaidCents > 0 || stats.invoicesUnpaid > 0) BillingStatus.Unbilled.color() else muted,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.End,
        )
    }
}

/** Shown under an opened client or project: effective rate and miles, then an Edit button. */
@Composable
fun ItemDetails(stats: ItemStats, currency: String, indent: Dp, info: List<Pair<String, String>>, editLabel: String, onEdit: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = indent, top = 8.dp, bottom = 8.dp),
    ) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        info.forEach { (label, value) -> Line(label, value) }
        Line("Effective hourly rate", stats.effectiveHourlyCents?.let { "${formatMoney(it, currency)}/h" } ?: "—")
        Line(
            "Miles",
            if (stats.mileageTenths == 0) "—"
            else "${formatMiles(stats.mileageTenths)} mi" + if (stats.mileageCents > 0) " · ${formatMoney(stats.mileageCents, currency)}" else "",
        )
    }
    androidx.compose.material3.IconButton(onClick = onEdit, modifier = Modifier.align(Alignment.Top)) {
        Icon(Icons.Filled.Edit, contentDescription = editLabel, tint = MaterialTheme.colorScheme.primary)
    }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        // The label keeps its width; a long value wraps in the space left.
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp))
    }
}
