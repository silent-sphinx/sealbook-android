package com.sealbook.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.sealbook.app.data.model.AccentKey
import com.sealbook.app.data.model.DEFAULT_ACCENT
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun darkScheme(accent: AccentPalette) = darkColorScheme(
    primary = accent.base,
    onPrimary = Background,
    background = Background,
    surface = Panel,
    onSurface = TextPrimary,
    surfaceVariant = Surface,
    onSurfaceVariant = TextMuted,
    outline = Line,
    error = Danger,
    onError = Background,
    surfaceContainerHighest = Surface,
)

@Composable
fun SealbookTheme(
    accent: AccentKey = DEFAULT_ACCENT,
    content: @Composable () -> Unit
) {
    val palette = remember(accent) { accentPalette(accent) }
    CompositionLocalProvider(LocalAccentPalette provides palette) {
        MaterialTheme(
            colorScheme = remember(palette) { darkScheme(palette) },
            typography = Typography(
                headlineLarge = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.5).sp,
                ),
                titleLarge = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.3).sp,
                ),
            ),
            content = content,
        )
    }
}
