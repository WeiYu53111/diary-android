package com.wy.diary.ui.screen

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

@Composable
internal fun JournalTheme(content: @Composable (dark: Boolean) -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val colors = MaterialTheme.colorScheme.copy(
        primary = if (dark) Color(0xFF9EDAC4) else Color(0xFF216451),
        onPrimary = if (dark) Color(0xFF113B32) else Color.White,
        primaryContainer = if (dark) Color(0xFF27493F) else Color(0xFFDEEEE5),
        onPrimaryContainer = if (dark) Color(0xFFCEEFE1) else Color(0xFF174C3C),
        surface = if (dark) Color(0xFF162322) else Color(0xFFFFFCF5),
        onSurface = if (dark) Color(0xFFEBF1E9) else Color(0xFF223933),
        onSurfaceVariant = if (dark) Color(0xFFB2C5BF) else Color(0xFF5D7069)
    )
    MaterialTheme(colorScheme = colors) {
        content(dark)
    }
}
