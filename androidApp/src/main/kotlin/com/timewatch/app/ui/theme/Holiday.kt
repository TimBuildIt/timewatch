package com.timewatch.app.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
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

/**
 * A Santa hat, its tip flopping to the right, [width] wide (taller than wide). Its white band is the
 * bottom fifth: line that up with the top edge of what it sits on. It keeps its size even in a smaller box.
 */
@Composable
fun SantaHat(modifier: Modifier = Modifier, width: androidx.compose.ui.unit.Dp = 30.dp) {
    Canvas(modifier.requiredSize(width = width, height = width * 34f / 30f)) {
        val w = size.width
        val h = size.height
        val red = Color(0xFFD32F2F)
        val shade = Color(0xFF9A0007)
        val fur = Color.White
        // The red cone, its tip flopping over to the right.
        val cone = Path().apply {
            moveTo(w * 0.08f, h * 0.82f)
            cubicTo(w * 0.12f, h * 0.35f, w * 0.35f, h * 0.00f, w * 0.62f, h * 0.06f)
            cubicTo(w * 0.80f, h * 0.10f, w * 0.92f, h * 0.25f, w * 0.92f, h * 0.46f)
            lineTo(w * 0.80f, h * 0.42f)
            cubicTo(w * 0.72f, h * 0.30f, w * 0.70f, h * 0.55f, w * 0.90f, h * 0.82f)
            close()
        }
        drawPath(cone, red)
        drawPath(cone, shade, style = Stroke(1.dp.toPx()))
        // Fur band and pom-pom.
        drawRoundRect(
            fur, Offset(w * 0.02f, h * 0.76f), Size(w * 0.96f, h * 0.20f),
            androidx.compose.ui.geometry.CornerRadius(h * 0.10f),
        )
        drawCircle(fur, radius = w * 0.12f, center = Offset(w * 0.88f, h * 0.48f))
    }
}

/** A manger with a star above it, for the Home tab during Christmas (24 × 24, tinted like any icon). */
val MangerIcon: ImageVector by lazy {
    ImageVector.Builder("Manger", 24.dp, 24.dp, 24f, 24f).apply {
        // Star.
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 1f); lineTo(13f, 3.6f); lineTo(15.6f, 4f); lineTo(13.5f, 5.6f); lineTo(14.2f, 8f)
            lineTo(12f, 6.6f); lineTo(9.8f, 8f); lineTo(10.5f, 5.6f); lineTo(8.4f, 4f); lineTo(11f, 3.6f); close()
        }
        // Straw poking out of the trough.
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.4f, strokeLineCap = StrokeCap.Round) {
            moveTo(6f, 11f); lineTo(4.5f, 9f)
            moveTo(9f, 11f); lineTo(8.5f, 8.8f)
            moveTo(15f, 11f); lineTo(15.5f, 8.8f)
            moveTo(18f, 11f); lineTo(19.5f, 9f)
        }
        // Trough.
        path(fill = SolidColor(Color.Black)) {
            moveTo(2.5f, 11f); lineTo(21.5f, 11f); lineTo(18.5f, 16f); lineTo(5.5f, 16f); close()
        }
        // Crossed legs.
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round) {
            moveTo(5f, 15f); lineTo(9f, 22f)
            moveTo(9f, 15f); lineTo(5f, 22f)
            moveTo(15f, 15f); lineTo(19f, 22f)
            moveTo(19f, 15f); lineTo(15f, 22f)
        }
    }.build()
}
