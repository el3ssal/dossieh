package com.el3ssal.dossieh.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The three Dossieh themes, matching the approved prototype. */
enum class DossiehThemeMode { LIGHT, DARK, AMOLED }

// Prototype palette: eye-comfortable off-white, petroleum accent, warm ink.
private val Accent = Color(0xFF0E7490)

private val LightColors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    background = Color(0xFFFAF9F6),
    onBackground = Color(0xFF1C1917),
    surface = Color.White,
    onSurface = Color(0xFF1C1917),
    surfaceVariant = Color(0xFFF0EFEC),
    onSurfaceVariant = Color(0xFF78716C),
    outline = Color(0xFFE7E5E4),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF082F3A),
    background = Color(0xFF17181C),
    onBackground = Color(0xFFF5F5F4),
    surface = Color(0xFF22242A),
    onSurface = Color(0xFFF5F5F4),
    surfaceVariant = Color(0xFF26282F),
    onSurfaceVariant = Color(0xFFA8A29E),
    outline = Color(0xFF33363F),
)

private val AmoledColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF082F3A),
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF0D0D0F),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF141416),
    onSurfaceVariant = Color(0xFFA3A3A3),
    outline = Color(0xFF262626),
)

@Composable
fun DossiehTheme(
    mode: DossiehThemeMode? = null,
    content: @Composable () -> Unit,
) {
    // Null mode follows the system (light/dark); AMOLED is an explicit choice
    // the settings screen will offer in a later piece.
    val effective = mode ?: if (isSystemInDarkTheme()) {
        DossiehThemeMode.DARK
    } else {
        DossiehThemeMode.LIGHT
    }
    val colors = when (effective) {
        DossiehThemeMode.LIGHT -> LightColors
        DossiehThemeMode.DARK -> DarkColors
        DossiehThemeMode.AMOLED -> AmoledColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
