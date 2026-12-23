package com.bspblueprint.aihelper.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Teal = Color(0xFF0F766E)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (dark) darkColorScheme(primary = Color(0xFF5EEAD4), secondary = Color(0xFF93C5FD), background = Color(0xFF0B1215), surface = Color(0xFF0B1215))
        else lightColorScheme(primary = Teal, secondary = Color(0xFF1D4ED8)),
        content = content,
    )
}
