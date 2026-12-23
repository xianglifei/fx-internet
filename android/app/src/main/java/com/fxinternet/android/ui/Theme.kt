package com.fxinternet.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class FxPalette(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val border: Color,
    val text: Color,
    val dim: Color,
    val accent: Color,
    val ok: Color,
    val warn: Color,
    val bad: Color
)

private val LightFxPalette = FxPalette(
    bg = Color(0xFFE9EDF3),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFF3F5F9),
    border = Color(0xFFDDE3EC),
    text = Color(0xFF1B2334),
    dim = Color(0xFF5F6D84),
    accent = Color(0xFF3457FF),
    ok = Color(0xFF15803D),
    warn = Color(0xFFB45309),
    bad = Color(0xFFC2364A)
)

private val DarkFxPalette = FxPalette(
    bg = Color(0xFF0B101A),
    surface = Color(0xFF121927),
    surface2 = Color(0xFF1A2333),
    border = Color(0xFF243145),
    text = Color(0xFFE7EDF6),
    dim = Color(0xFF8FA0B8),
    accent = Color(0xFF7D95FF),
    ok = Color(0xFF3ECF8E),
    warn = Color(0xFFF2B13D),
    bad = Color(0xFFF3717F)
)

val LocalFxPalette = staticCompositionLocalOf { LightFxPalette }

@Composable
fun FxInternetTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val fx = if (darkTheme) DarkFxPalette else LightFxPalette
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = fx.accent,
            onPrimary = Color(0xFF0B101A),
            primaryContainer = Color(0xFF1E2D52),
            onPrimaryContainer = Color(0xFFDCE4FF),
            secondary = fx.accent,
            onSecondary = Color(0xFF0B101A),
            secondaryContainer = Color(0xFF1E2D52),
            onSecondaryContainer = Color(0xFFDCE4FF),
            tertiary = fx.ok,
            background = fx.bg,
            surface = fx.surface,
            surfaceVariant = fx.surface2,
            surfaceContainerLowest = fx.bg,
            surfaceContainerLow = fx.surface,
            surfaceContainer = fx.surface,
            surfaceContainerHigh = fx.surface2,
            surfaceContainerHighest = Color(0xFF222E42),
            onBackground = fx.text,
            onSurface = fx.text,
            onSurfaceVariant = fx.dim,
            outline = fx.border,
            outlineVariant = fx.border,
            error = fx.bad
        )
    } else {
        lightColorScheme(
            primary = fx.accent,
            onPrimary = Color.White,
            primaryContainer = Color(0xFFE8EDFF),
            onPrimaryContainer = fx.accent,
            secondary = fx.accent,
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFE8EDFF),
            onSecondaryContainer = fx.accent,
            tertiary = fx.ok,
            background = fx.bg,
            surface = fx.surface,
            surfaceVariant = fx.surface2,
            surfaceContainerLowest = fx.surface,
            surfaceContainerLow = fx.surface,
            surfaceContainer = fx.surface,
            surfaceContainerHigh = fx.surface2,
            surfaceContainerHighest = Color(0xFFE6EBF3),
            onBackground = fx.text,
            onSurface = fx.text,
            onSurfaceVariant = fx.dim,
            outline = fx.border,
            outlineVariant = fx.border,
            error = fx.bad
        )
    }

    CompositionLocalProvider(LocalFxPalette provides fx) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
