package com.timewatch.app.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** The seasonal look in effect, if any. */
enum class Holiday { Christmas }

val LocalHoliday = compositionLocalOf<Holiday?> { null }

// Christmas: bright red buttons, evergreen containers, gold accents. Saturated, no pastels.
internal val ChristmasLight = lightColorScheme(
    primary = Color(0xFFC62828),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1B5E20),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF2E7D32),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2E7D32),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFF9A825),
    onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFFFFC107),
    onTertiaryContainer = Color(0xFF3A2A00),
    error = Color(0xFFB71C1C),
    onError = Color.White,
)

internal val ChristmasDark = darkColorScheme(
    primary = Color(0xFFEF5350),
    onPrimary = Color(0xFF3B0000),
    primaryContainer = Color(0xFF1B5E20),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF66BB6A),
    onSecondary = Color(0xFF00390A),
    secondaryContainer = Color(0xFF2E7D32),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFFFCA28),
    onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFFFFB300),
    onTertiaryContainer = Color(0xFF3A2A00),
    error = Color(0xFFFF5252),
    onError = Color.White,
    background = Color(0xFF14110F),
    surface = Color(0xFF14110F),
)

private val Bulbs = listOf(Color(0xFFE53935), Color(0xFF43A047), Color(0xFFFFC107), Color(0xFF1E88E5))

/** A string of colored lights draped across the width (static: no animation, so no extra battery use). */
@Composable
fun ChristmasLights(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(18.dp)) {
        val spacing = 28.dp.toPx()
        val sag = 5.dp.toPx()
        val top = 2.dp.toPx()
        val count = (size.width / spacing).toInt().coerceAtLeast(1)
        val step = size.width / count
        // The wire: a shallow swag between each pair of bulbs.
        val wire = Path().apply {
            moveTo(0f, top)
            repeat(count) { i ->
                val x0 = i * step
                quadraticTo(x0 + step / 2, top + sag * 2, x0 + step, top)
            }
        }
        drawPath(wire, Color(0xFF2E4A2E), style = Stroke(1.5.dp.toPx()))
        val bulbW = 6.dp.toPx()
        val bulbH = 9.dp.toPx()
        repeat(count) { i ->
            val cx = i * step + step / 2
            val cy = top + sag // bottom of the swag
            val color = Bulbs[i % Bulbs.size]
            drawRect(Color(0xFF555555), Offset(cx - bulbW / 4, cy - 1.dp.toPx()), Size(bulbW / 2, 3.dp.toPx()))
            drawOval(color.copy(alpha = 0.35f), Offset(cx - bulbW, cy), Size(bulbW * 2, bulbH * 1.3f))
            drawOval(color, Offset(cx - bulbW / 2, cy + 2.dp.toPx()), Size(bulbW, bulbH))
        }
    }
}
