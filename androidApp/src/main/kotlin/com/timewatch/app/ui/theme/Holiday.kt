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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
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
        // Snow settled on the top of the hat, building up with the drift on the tab bar.
        val snow = SnowPile.depth
        if (h * 0.08f * snow >= 1.5f) {
            // A small mound on the crown only, not the whole slope.
            val thick = kotlin.math.round(h * 0.08f * snow)
            val cap = Path().apply {
                moveTo(w * 0.42f, h * 0.08f)
                cubicTo(w * 0.48f, h * 0.04f, w * 0.56f, h * 0.035f, w * 0.62f, h * 0.06f)
                cubicTo(w * 0.66f, h * 0.07f, w * 0.69f, h * 0.075f, w * 0.71f, h * 0.09f)
            }
            translate(top = -thick * 0.35f) {
                drawPath(cap, Color(0xFFF7F9FC), style = Stroke(width = thick * 0.7f, cap = StrokeCap.Round))
                // A lump in the middle, so it looks piled rather than painted on.
                drawCircle(Color(0xFFF7F9FC), thick * 0.6f, Offset(w * 0.56f, h * 0.045f - thick * 0.15f))
            }
        }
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

/**
 * How much snow has piled up, 0 to 1: on the tab bar and on the hats. It builds while the snow falls on screen
 * (about 10 minutes to the full drift) and lives only as long as the app's process, so it starts again from
 * nothing once the app is cleared from the recent apps.
 */
object SnowPile {
    private const val FILL_SECONDS = 1200f
    // It grows in 100 small steps rather than a little every frame: redrawing the pile at a slightly different
    // fraction of a pixel each frame made its edges shimmer while it was thin.
    private const val STEPS = 100
    private var raw = 0f
    private val state = androidx.compose.runtime.mutableFloatStateOf(0f)
    /** Read it while drawing, so only the drawing repeats as it grows. */
    val depth: Float get() = state.floatValue
    fun add(seconds: Float) {
        if (raw >= 1f) return
        raw = (raw + seconds / FILL_SECONDS).coerceAtMost(1f)
        val stepped = kotlin.math.floor(raw * STEPS) / STEPS
        if (stepped != state.floatValue) state.floatValue = stepped
    }
}

/**
 * A light snowfall drawn over the screen at Christmas: a dozen small flakes drifting down and swaying a little.
 * Only the drawing repeats each frame (nothing recomposes), it never takes touches, and it pauses whenever the
 * app is in the background.
 */
@Composable
fun Snowfall(modifier: Modifier = Modifier, flakes: Int = 12) {
    class Flake(val x: Float, val phase: Float, val speed: Float, val radius: Float, val sway: Float, val alpha: Float)
    val all = androidx.compose.runtime.remember(flakes) {
        val r = kotlin.random.Random(2026)
        List(flakes) {
            Flake(
                x = r.nextFloat(),
                phase = r.nextFloat(),
                speed = 22f + r.nextFloat() * 30f, // dp per second
                radius = 1.5f + r.nextFloat() * 1.8f, // dp
                sway = 6f + r.nextFloat() * 10f, // dp
                alpha = 0.35f + r.nextFloat() * 0.4f,
            )
        }
    }
    var seconds by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val start = androidx.compose.runtime.withFrameNanos { it }
        var last = start
        while (true) androidx.compose.runtime.withFrameNanos {
            seconds = (it - start) / 1_000_000_000f
            // Gaps (the app in the background, a dropped frame) don't count toward the pile.
            SnowPile.add(((it - last) / 1_000_000_000f).coerceAtMost(0.1f))
            last = it
        }
    }
    // White on the dark theme; a soft grey-blue on a light one, where white would vanish.
    val color = if (androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f) Color.White else Color(0xFF8FA8C2)
    Canvas(modifier) {
        val t = seconds
        val travel = size.height + 20.dp.toPx()
        all.forEach { f ->
            val y = ((f.phase * travel + t * f.speed.dp.toPx()) % travel) - 10.dp.toPx()
            val x = f.x * size.width + kotlin.math.sin(t * 0.8f + f.phase * 6.283f) * f.sway.dp.toPx()
            drawCircle(color.copy(alpha = f.alpha), f.radius.dp.toPx(), Offset(x, y))
        }
    }
}

/** A low, uneven bank of snow along the bottom of whatever it is drawn over (the tab bar), up to 10 dp tall as [SnowPile] fills. */
@Composable
fun SnowDrift(modifier: Modifier = Modifier) {
    val color = if (androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFFF2F5F8) else Color(0xFFDCE6F0)
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val w = size.width
        // Whole pixels only, so a thin drift has crisp edges.
        val h = kotlin.math.round(size.height * SnowPile.depth)
        if (h < 2f) return@Canvas
        // Gentle humps of different sizes, fixed so the drift doesn't move.
        val humps = listOf(0.00f to 0.55f, 0.11f to 0.85f, 0.24f to 0.45f, 0.37f to 1.00f, 0.52f to 0.60f, 0.64f to 0.90f, 0.78f to 0.50f, 0.90f to 0.80f, 1.00f to 0.55f)
        val path = Path().apply {
            moveTo(0f, size.height)
            lineTo(0f, size.height - humps.first().second * h)
            humps.zipWithNext().forEach { (a, b) ->
                val x0 = a.first * w; val y0 = size.height - a.second * h
                val x1 = b.first * w; val y1 = size.height - b.second * h
                cubicTo(x0 + (x1 - x0) / 2, y0, x0 + (x1 - x0) / 2, y1, x1, y1)
            }
            lineTo(w, size.height)
            close()
        }
        drawPath(path, color)
    }
}
