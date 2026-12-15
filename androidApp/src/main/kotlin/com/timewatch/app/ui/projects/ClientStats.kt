package com.timewatch.app.ui.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.TimewatchApp
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.components.color
import com.timewatch.app.ui.rememberNow
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.time.TimeRange
import com.timewatch.shared.time.formatHoursMinutes
import kotlinx.datetime.Instant
import kotlin.time.Duration

/** Totals of one client over all recorded time. */
data class ClientStats(
    val entries: Int,
    val worked: Duration,
    val amountCents: Long?,
    val byStatus: Map<BillingStatus, Pair<Duration, Long?>>,
    val invoicesPaid: Int,
    val invoicesUnpaid: Int,
    val unpaidInvoiceCents: Long,
) {
    /** Money earned per hour worked, overtime included. */
    val effectiveHourlyCents: Long?
        get() = amountCents?.takeIf { worked.inWholeSeconds > 0 }?.let { it * 3600 / worked.inWholeSeconds }

    companion object {
        val EMPTY = ClientStats(0, Duration.ZERO, null, emptyMap(), 0, 0, 0)
    }
}

private val ALL_TIME = TimeRange(Instant.parse("1970-01-01T00:00:00Z"), Instant.parse("2200-01-01T00:00:00Z"))

/** Stats for every client (key null = entries without a client), from all entries and invoices. */
@Composable
fun rememberClientStats(vm: EntriesViewModel, catalog: Catalog): Map<String?, ClientStats> {
    val container = (LocalContext.current.applicationContext as TimewatchApp).container
    val entries by remember { vm.observe(ALL_TIME) }.collectAsStateWithLifecycle(emptyList())
    val invoices by remember { container.invoices.observe(container.accountId) }.collectAsStateWithLifecycle(emptyList())
    val now by rememberNow()
    return remember(entries, invoices, catalog, now) {
        val sheet = vm.timesheet(entries, now, catalog)
        entries.groupBy { it.work.clientId }.mapValues { (clientId, list) ->
            fun amountOf(items: List<com.timewatch.shared.model.TimeEntry>) =
                items.mapNotNull { sheet.entryAmount(it.id) }.takeIf { it.isNotEmpty() }?.sum()
            fun workedOf(items: List<com.timewatch.shared.model.TimeEntry>) =
                items.fold(Duration.ZERO) { t, e -> t + sheet.entryWorked(e.id) }
            val mine = invoices.filter { it.clientId == clientId }
            ClientStats(
                entries = list.size,
                worked = workedOf(list),
                amountCents = amountOf(list),
                byStatus = list.groupBy { it.billingStatus }.mapValues { (_, l) -> workedOf(l) to amountOf(l) },
                invoicesPaid = mine.count { it.paid },
                invoicesUnpaid = mine.count { !it.paid },
                unpaidInvoiceCents = mine.filter { !it.paid }.sumOf { it.totalCents ?: 0 },
            )
        }
    }
}

/** Shown under an opened client: totals, then an Edit button. */
@Composable
fun ClientDetails(stats: ClientStats, currency: String, onEdit: () -> Unit) {
    fun money(c: Long?) = c?.let { formatMoney(it, currency) } ?: "—"
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = 40.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (stats.entries == 0) {
            Text("No time recorded yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Line("Hours worked", "${stats.worked.formatHoursMinutes()} · ${stats.entries} ${if (stats.entries == 1) "entry" else "entries"}", bold = true)
            Line("Earned", money(stats.amountCents), bold = true)
            Line("Effective hourly rate", stats.effectiveHourlyCents?.let { "${formatMoney(it, currency)}/h" } ?: "—")
            listOf(BillingStatus.Paid, BillingStatus.Invoiced, BillingStatus.Unbilled).forEach { s ->
                val (worked, amount) = stats.byStatus[s] ?: return@forEach
                Row(Modifier.fillMaxWidth()) {
                    Text("■ ", color = s.color())
                    Text(if (s == BillingStatus.Invoiced) "Invoiced, not paid" else s.label, modifier = Modifier.weight(1f))
                    Text("${worked.formatHoursMinutes()}  ${money(amount)}")
                }
            }
            Line("Invoices", "${stats.invoicesPaid} paid · ${stats.invoicesUnpaid} unpaid")
            if (stats.unpaidInvoiceCents > 0) Line("Owed on invoices", formatMoney(stats.unpaidInvoiceCents, currency))
        }
        OutlinedButton(onClick = onEdit, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(top = 4.dp)) {
            Icon(Icons.Filled.Edit, contentDescription = null)
            Text("  Edit client")
        }
    }
}

@Composable
private fun Line(label: String, value: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = if (bold) FontWeight.SemiBold else null)
    }
}
