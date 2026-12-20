package com.timewatch.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timewatch.app.ui.Fmt
import com.timewatch.shared.time.formatHm
import com.timewatch.shared.time.formatRoundHours
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.time.Duration

@Composable
fun StatTile(label: String, value: Duration, modifier: Modifier = Modifier) {
    StatTile(label, value.formatHm(), modifier)
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // One line: the text shrinks until it fits ("832h 30m" in a third of the screen).
            val base = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
            var style by remember(value) { mutableStateOf(base) }
            Text(
                value,
                style = style,
                maxLines = 1,
                softWrap = false,
                onTextLayout = { if (it.didOverflowWidth && style.fontSize.value > 12f) style = style.copy(fontSize = style.fontSize * 0.92f) },
            )
        }
    }
}

@Composable
fun MonthSwitcher(month: LocalDate, onChange: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(month.minus(1, DateTimeUnit.MONTH)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
        }
        Text(
            Fmt.monthYear(month),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onChange(month.plus(1, DateTimeUnit.MONTH)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
        }
    }
}

/** One bar. [parts] (bottom to top) split it into colored pieces; empty draws one plain bar. */
data class Bar(val label: String, val value: Duration, val parts: List<Pair<Color, Duration>> = emptyList(), val amountLabel: String? = null)

/** Simple vertical bar chart of hours. */
@Composable
fun BarChart(bars: List<Bar>, modifier: Modifier = Modifier, chartHeight: Int = 140) {
    val max = bars.maxOfOrNull { it.value }?.takeIf { it > Duration.ZERO } ?: Duration.ZERO
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().height(chartHeight.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            bars.forEach { bar ->
                val fraction = if (max == Duration.ZERO) 0f else (bar.value / max).toFloat()
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
                    if (bar.value > Duration.ZERO) {
                        Text(
                            bar.value.formatRoundHours(),
                            fontSize = 9.sp,
                            lineHeight = 10.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        bar.amountLabel?.let {
                            Text(
                                it,
                                fontSize = 8.sp,
                                lineHeight = 10.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                    if (bar.parts.isEmpty() || bar.value == Duration.ZERO) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(fraction.coerceIn(0.01f, 0.85f))
                                .background(if (bar.value > Duration.ZERO) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        )
                    } else {
                        Column(Modifier.fillMaxWidth().fillMaxHeight(fraction.coerceIn(0.01f, 0.85f))) {
                            // Drawn top to bottom, so reverse the bottom-to-top parts.
                            bar.parts.asReversed().filter { it.second > Duration.ZERO }.forEach { (color, value) ->
                                Box(Modifier.fillMaxWidth().weight((value / bar.value).toFloat()).background(color))
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            bars.forEach {
                Text(
                    it.label,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Dropdown / tree arrow: points right while closed, down while open. */
@Composable
fun ExpandArrow(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: androidx.compose.ui.graphics.Color = androidx.compose.material3.LocalContentColor.current,
) {
    Icon(
        if (expanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier,
    )
}
