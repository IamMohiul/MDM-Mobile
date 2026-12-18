package com.personal.mdm.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.personal.mdm.data.Category

// Same palette as the PC app (app/ui/style.css).
object Palette {
    val accent = Color(0xFF3B82F6)
    val accent2 = Color(0xFF2563EB)
    val ok = Color(0xFF22C55E)
    val warn = Color(0xFFF59E0B)
    val bad = Color(0xFFEF4444)

    fun category(c: Category): Color = when (c) {
        Category.VIDEO -> Color(0xFFEF4444)
        Category.MUSIC -> Color(0xFFA855F7)
        Category.DOCUMENTS -> Color(0xFF3B82F6)
        Category.COMPRESSED -> Color(0xFFF59E0B)
        Category.PROGRAMS -> Color(0xFF22C55E)
        Category.IMAGES -> Color(0xFF06B6D4)
        Category.OTHER -> Color(0xFF8D95A6)
    }
}

private val Dark = darkColorScheme(
    primary = Palette.accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E3A6E),
    onPrimaryContainer = Color(0xFFDBE8FF),
    secondary = Palette.accent,
    background = Color(0xFF0E1014),
    onBackground = Color(0xFFE7E9EF),
    surface = Color(0xFF0E1014),
    onSurface = Color(0xFFE7E9EF),
    surfaceVariant = Color(0xFF1B1F29),
    onSurfaceVariant = Color(0xFF8D95A6),
    surfaceContainer = Color(0xFF151820),
    surfaceContainerLow = Color(0xFF151820),
    surfaceContainerHigh = Color(0xFF1B1F29),
    surfaceContainerHighest = Color(0xFF222838),
    outline = Color(0xFF262C38),
    outlineVariant = Color(0xFF262C38),
    error = Palette.bad,
)

private val Light = lightColorScheme(
    primary = Palette.accent2,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBE8FF),
    onPrimaryContainer = Color(0xFF1B2130),
    secondary = Palette.accent2,
    background = Color(0xFFF4F6FA),
    onBackground = Color(0xFF1B2130),
    surface = Color(0xFFF4F6FA),
    onSurface = Color(0xFF1B2130),
    surfaceVariant = Color(0xFFEEF2F8),
    onSurfaceVariant = Color(0xFF687187),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF8F9FC),
    surfaceContainerHighest = Color(0xFFEEF2F8),
    outline = Color(0xFFE1E5EE),
    outlineVariant = Color(0xFFE1E5EE),
    error = Palette.bad,
)

@Composable
fun MdmTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
