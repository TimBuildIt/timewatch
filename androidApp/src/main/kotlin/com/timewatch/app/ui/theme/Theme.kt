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

// Saturated colors (no pastels) for buttons and highlighted containers.
private val Light = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E88E5),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF00897B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF00ACC1),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFEF6C00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFB8C00),
    onTertiaryContainer = Color.White,
    error = Color(0xFFD32F2F),
    onError = Color.White,
)

private val Dark = darkColorScheme(
    primary = Color(0xFF42A5F5),
    onPrimary = Color(0xFF00213F),
    primaryContainer = Color(0xFF1565C0),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF26C6DA),
    onSecondary = Color(0xFF00363D),
    secondaryContainer = Color(0xFF00838F),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFFFA726),
    onTertiary = Color(0xFF3E2000),
    tertiaryContainer = Color(0xFFE65100),
    onTertiaryContainer = Color.White,
    error = Color(0xFFEF5350),
    onError = Color.White,
)

/** Squared-off look: corners are 0–2 dp instead of Material's rounded defaults. */
val SquareShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(2.dp),
    medium = RoundedCornerShape(2.dp),
    large = RoundedCornerShape(2.dp),
    extraLarge = RoundedCornerShape(2.dp),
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
    val scheme = if (settings.colors == ColorSource.Phone && dynamicColorAvailable) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (dark) Dark else Light
    }
    MaterialTheme(colorScheme = scheme, shapes = SquareShapes, content = content)
}
