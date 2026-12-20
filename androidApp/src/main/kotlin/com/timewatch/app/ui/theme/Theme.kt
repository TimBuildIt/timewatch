package com.timewatch.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.timewatch.app.AppSettings
import com.timewatch.app.ColorSource
import com.timewatch.app.DarkMode
import kotlinx.datetime.toLocalDateTime

// Saturated colors (no pastels) for buttons and highlighted containers.
private val Light = lightColorScheme(
    primary = Color(0xFF2E7D32),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF43A047),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF1565C0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF388E3C),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFEF6C00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFB8C00),
    onTertiaryContainer = Color.White,
    error = Color(0xFFD32F2F),
    onError = Color.White,
)

private val Dark = darkColorScheme(
    primary = Color(0xFF66BB6A),
    onPrimary = Color(0xFF00390A),
    primaryContainer = Color(0xFF2E7D32),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF42A5F5),
    onSecondary = Color(0xFF00213F),
    secondaryContainer = Color(0xFF2E7D32),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFFFA726),
    onTertiary = Color(0xFF3E2000),
    tertiaryContainer = Color(0xFFE65100),
    onTertiaryContainer = Color.White,
    error = Color(0xFFEF5350),
    onError = Color.White,
)

/** Left-edge colors of entry rows: red = not invoiced, yellow = invoiced, green = paid. */
object StatusColors {
    val Unbilled = Color(0xFFE53935)
    val Invoiced = Color(0xFFFDD835)
    val Paid = Color(0xFF43A047)
    /** The overtime part of paid work. */
    val PaidOvertime = Color(0xFF1E88E5)
}

/** Squared-off look: corners are 0–2 dp instead of Material's rounded defaults. */
val SquareShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(2.dp),
    medium = RoundedCornerShape(2.dp),
    large = RoundedCornerShape(2.dp),
    extraLarge = RoundedCornerShape(2.dp),
)

/** Dark colors on true black: the page is black, and raised surfaces are only just lifted off it. */
private fun androidx.compose.material3.ColorScheme.ultraBlack() = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF080808),
    surfaceContainer = Color(0xFF0E0E0E),
    surfaceContainerHigh = Color(0xFF161616),
    surfaceContainerHighest = Color(0xFF1E1E1E),
    surfaceBright = Color(0xFF242424),
    surfaceVariant = Color(0xFF1C1C1C),
    inverseOnSurface = Color.Black,
)

val dynamicColorAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun isDarkTheme(settings: AppSettings): Boolean = when (settings.darkMode) {
    DarkMode.System -> isSystemInDarkTheme()
    DarkMode.Light -> false
    DarkMode.Dark -> true
}

@Composable
fun TimewatchTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = isDarkTheme(settings)
    val context = LocalContext.current
    // Checked once per composition of the theme (the app is reopened daily anyway); local date.
    val holiday = if (settings.holidayThemes && com.timewatch.shared.time.Seasons.isChristmas(
            kotlinx.datetime.Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date,
        )
    ) Holiday.Christmas else null
    val base = if (holiday == Holiday.Christmas) {
        if (dark) ChristmasDark else ChristmasLight
    } else if (settings.colors == ColorSource.Phone && dynamicColorAvailable) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (dark) Dark else Light
    }
    val scheme = if (dark && settings.pureBlack) base.ultraBlack() else base
    androidx.compose.runtime.CompositionLocalProvider(LocalHoliday provides holiday) {
        MaterialTheme(colorScheme = scheme, shapes = SquareShapes, content = content)
    }
}
