package com.timewatch.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.theme.StatusColors
import com.timewatch.shared.pay.ClientTotals
import com.timewatch.shared.pay.DayTotals
import kotlin.time.Duration
import kotlin.time.DurationUnit

/** How bars and calendar days are colored: by billing status, or by each client's share of the hours or dollars. */
enum class ChartColoring(val label: String) {
    Status("Status"), ClientHours("Client hrs"), ClientDollars("Client $");

    val byClient get() = this != Status
}

/** Bright, non-status colors for clients (green, yellow and red mean billing status). */
object ClientPalette {
    private val colors = listOf(
        Color(0xFF1E88E5), Color(0xFFFB8C00), Color(0xFF8E24AA), Color(0xFF00897B), Color(0xFFD81B60),
        Color(0xFF3949AB), Color(0xFF00ACC1), Color(0xFFF4511E), Color(0xFF6D4C41), Color(0xFFC0CA33),
    )
    val NoClient = Color(0xFF757575)

    /** Colors in the order given (largest first); "no client" (null) is always gray. */
    fun assign(ranked: List<String?>): LinkedHashMap<String?, Color> {
        val out = LinkedHashMap<String?, Color>()
        var i = 0
        ranked.distinct().forEach { id -> out[id] = if (id == null) NoClient else colors[i++ % colors.size] }
        return out
    }
}

/** The status split of a day or period, bottom to top: paid (overtime part blue), invoiced, not invoiced. */
fun statusParts(t: DayTotals): List<Pair<Color, Duration>> = listOf(
    StatusColors.Paid to t.paid - t.paidOvertime,
    StatusColors.PaidOvertime to t.paidOvertime,
    StatusColors.Invoiced to t.invoiced,
    StatusColors.Unbilled to t.unbilled,
)

/**
 * The colored pieces of a bar (or calendar day) whose height is [worked], bottom to top.
 * Client modes split it by each client's share of the hours, or of the dollars ([extraCents] adds
 * invoice line items per client). Clients stack in [colors] order, so every bar stacks alike.
 * With no dollars at all the dollar mode falls back to the hours split.
 */
fun chartParts(
    coloring: ChartColoring,
    status: DayTotals,
    clients: Map<String?, ClientTotals>,
    colors: Map<String?, Color>,
    extraCents: Map<String?, Long> = emptyMap(),
): List<Pair<Color, Duration>> {
    if (!coloring.byClient) return statusParts(status)
    val worked = status.worked
    if (worked <= Duration.ZERO) return emptyList()
    val ids = colors.keys.filter { it in clients || (extraCents[it] ?: 0) != 0L } + (clients.keys - colors.keys)
    val hours = ids.associateWith { (clients[it]?.worked ?: Duration.ZERO).toDouble(DurationUnit.SECONDS) }
    val dollars = ids.associateWith { ((clients[it]?.amountCents ?: 0) + (extraCents[it] ?: 0)).toDouble().coerceAtLeast(0.0) }
    val shares = if (coloring == ChartColoring.ClientDollars && dollars.values.sum() > 0) dollars else hours
    val total = shares.values.sum().takeIf { it > 0 } ?: return emptyList()
    return ids.map { (colors[it] ?: ClientPalette.NoClient) to worked * (shares.getValue(it) / total) }
}

/** A compact two-column legend: a color square and a name each. */
@Composable
fun ClientLegend(items: List<Pair<String, Color>>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (name, color) ->
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(color))
                        Text(
                            name,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}
