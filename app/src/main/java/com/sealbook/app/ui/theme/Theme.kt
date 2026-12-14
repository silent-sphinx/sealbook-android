package com.sealbook.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.sealbook.app.data.model.AccentKey
import com.sealbook.app.data.model.DEFAULT_ACCENT

/** Material's own components (dialogs, menus, switches) drawn from the same palette. */
private fun materialScheme(colors: SealbookColors): ColorScheme {
    val base = if (colors.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = colors.accent,
        onPrimary = colors.onAccent,
        background = colors.background,
        onBackground = colors.text,
        surface = colors.panel,
        onSurface = colors.text,
        surfaceVariant = colors.surface,
        onSurfaceVariant = colors.mute,
        // Dialogs and menus float on `elevated`, as desktop's modals do; sheets sit on `panel`.
        surfaceContainerHighest = colors.surface,
        surfaceContainerHigh = colors.elevated,
        surfaceContainer = colors.elevated,
        surfaceContainerLow = colors.panel,
        surfaceContainerLowest = colors.background,
        surfaceTint = Color.Transparent,
        outline = colors.line,
        outlineVariant = colors.lineLight,
        error = colors.danger,
        onError = colors.onAccent,
    )
}

@Composable
fun SealbookTheme(
    accent: AccentKey = DEFAULT_ACCENT,
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = remember(accent, dark) { if (dark) darkColors(accent) else lightColors(accent) }
    CompositionLocalProvider(LocalSealbookColors provides colors) {
        MaterialTheme(
            colorScheme = remember(colors) { materialScheme(colors) },
            typography = SealbookTypography,
            shapes = SealbookShapes,
        ) {
            ProvideTextStyle(DefaultTextStyle, content)
        }
    }
}

object SealbookTheme {
    val colors: SealbookColors
        @Composable @ReadOnlyComposable get() = LocalSealbookColors.current
}
