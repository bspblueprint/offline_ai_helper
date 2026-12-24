package com.bspblueprint.aihelper.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

// The app's own calm colours: warm paper in the light, deep slate in the dark, with a teal accent.
private val Light = lightColorScheme(
    primary = Color(0xFF0F766E), onPrimary = Color.White,
    primaryContainer = Color(0xFFE7EFEC), onPrimaryContainer = Color(0xFF1C2B27),
    secondary = Color(0xFF475569), secondaryContainer = Color(0xFFEFEDE7),
    background = Color(0xFFFAF8F4), surface = Color(0xFFFAF8F4), onBackground = Color(0xFF22201C), onSurface = Color(0xFF22201C),
    surfaceVariant = Color(0xFFF0EDE6), onSurfaceVariant = Color(0xFF6B675F), outline = Color(0xFFD9D4CA),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF5EC4B6), onPrimary = Color(0xFF00201C),
    primaryContainer = Color(0xFF2A3331), onPrimaryContainer = Color(0xFFE2ECE9),
    secondary = Color(0xFFA8B3C2), secondaryContainer = Color(0xFF2B2A28),
    background = Color(0xFF1F1E1C), surface = Color(0xFF1F1E1C), onBackground = Color(0xFFECE9E3), onSurface = Color(0xFFECE9E3),
    surfaceVariant = Color(0xFF2B2A27), onSurfaceVariant = Color(0xFFA9A49A), outline = Color(0xFF45423D),
)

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
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
