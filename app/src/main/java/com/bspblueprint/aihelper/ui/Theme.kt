package com.bspblueprint.aihelper.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

// The app's own calm colours: warm paper in the light, deep slate in the dark, with a teal accent and the orange of the robot's scarf.
// Every colour that Material's parts use is set here. One that isn't comes out in Material's own purple.
private val Light = lightColorScheme(
    primary = Color(0xFF0F766E), onPrimary = Color.White, surfaceTint = Color(0xFF0F766E), inversePrimary = Color(0xFF5EC4B6),
    primaryContainer = Color(0xFFDCEBE6), onPrimaryContainer = Color(0xFF1C2B27),
    secondary = Color(0xFF475569), onSecondary = Color.White, secondaryContainer = Color(0xFFE9E5DB), onSecondaryContainer = Color(0xFF2B2822),
    tertiary = Color(0xFF9A5B00), onTertiary = Color.White, tertiaryContainer = Color(0xFFFBE6C6), onTertiaryContainer = Color(0xFF3A2300),
    background = Color(0xFFFAF8F4), surface = Color(0xFFFAF8F4), onBackground = Color(0xFF22201C), onSurface = Color(0xFF22201C),
    surfaceVariant = Color(0xFFF0EDE6), onSurfaceVariant = Color(0xFF625E56), outline = Color(0xFFCFC9BD), outlineVariant = Color(0xFFE2DDD2),
    surfaceBright = Color(0xFFFAF8F4), surfaceDim = Color(0xFFE2DDD2), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F2EC),
    surfaceContainer = Color(0xFFF0EDE6), surfaceContainerHigh = Color(0xFFEAE6DD), surfaceContainerHighest = Color(0xFFE4DFD5),
    error = Color(0xFFC0322B), onError = Color.White, errorContainer = Color(0xFFF9DEDB), onErrorContainer = Color(0xFF410E0B),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF5EC4B6), onPrimary = Color(0xFF00201C), surfaceTint = Color(0xFF5EC4B6), inversePrimary = Color(0xFF0F766E),
    primaryContainer = Color(0xFF2C3E3A), onPrimaryContainer = Color(0xFFE2ECE9),
    secondary = Color(0xFFA8B3C2), onSecondary = Color(0xFF1B222C), secondaryContainer = Color(0xFF34322E), onSecondaryContainer = Color(0xFFECE9E3),
    tertiary = Color(0xFFF2B65C), onTertiary = Color(0xFF3A2300), tertiaryContainer = Color(0xFF4A3614), onTertiaryContainer = Color(0xFFFBE6C6),
    background = Color(0xFF1F1E1C), surface = Color(0xFF1F1E1C), onBackground = Color(0xFFECE9E3), onSurface = Color(0xFFECE9E3),
    surfaceVariant = Color(0xFF2B2A27), onSurfaceVariant = Color(0xFFB3AEA3), outline = Color(0xFF55524B), outlineVariant = Color(0xFF3B3935),
    surfaceBright = Color(0xFF3B3935), surfaceDim = Color(0xFF1F1E1C), surfaceContainerLowest = Color(0xFF191816), surfaceContainerLow = Color(0xFF252421),
    surfaceContainer = Color(0xFF2B2A27), surfaceContainerHigh = Color(0xFF34322E), surfaceContainerHighest = Color(0xFF3E3C37),
    error = Color(0xFFF08A80), onError = Color(0xFF3B0906), errorContainer = Color(0xFF6E211B), onErrorContainer = Color(0xFFF9DEDB),
)

/** Three roundings, the same on every screen: small things, code and rows, and cards. */
private val Rounded = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp))

@Composable
fun AppTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    // The clock and battery at the top, and the buttons at the bottom, follow the app's theme and not the phone's,
    // so that they are never black on the dark theme.
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = Rounded, content = content)
}
