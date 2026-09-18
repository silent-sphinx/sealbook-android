package com.sealbook.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val SealDarkScheme = darkColorScheme(
    primary = Accent,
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
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SealDarkScheme,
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
