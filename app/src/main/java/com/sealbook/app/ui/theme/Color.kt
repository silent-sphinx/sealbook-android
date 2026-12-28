package com.sealbook.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.sealbook.app.data.model.AccentKey
import com.sealbook.app.data.model.DEFAULT_ACCENT

/**
 * The palette both themes share the shape of. The base colours come from the shared fixture
 * `sealbook/crates/sealbook-protocol/fixtures/design/tokens.json` (`colors`, `colors_light`,
 * `accents_light`); the mixed tones follow sealbook-desktop's `ui/theme.slint` line for line.
 */
@Immutable
class SealbookColors(
    val isDark: Boolean,
    val background: Color,
    val panel: Color,
    val surface: Color,
    val elevated: Color,
    val line: Color,
    val lineLight: Color,
    val text: Color,
    val mute: Color,
    val danger: Color,
    /** Not in the fixture: desktop's warning and success, with darker light-mode shades for contrast. */
    val warning: Color,
    val success: Color,
    /** Blue whatever the accent, so that information reads the same for everyone. Desktop's too. */
    val info: Color,
    val onAccent: Color,
    val accent: Color,
    /** Stored per accent rather than derived: it backs focus borders, where a darkened base reads as muddy. */
    val accentDim: Color,
) {
    val faint: Color = lerp(background, mute, 0.72f)
    val hover: Color = text.copy(alpha = 0.05f)
    val pressed: Color = text.copy(alpha = 0.08f)

    /** The "you are here" fill: the active tab, the selected row, a checked control. */
    val accentSoft: Color = accent.copy(alpha = 0.14f)
    val accentFaint: Color = accent.copy(alpha = 0.07f)
    val accentLine: Color = accent.copy(alpha = 0.40f)
    val accentRing: Color = accent.copy(alpha = 0.25f)
    val accentGlow: Color = accent.copy(alpha = 0.08f)

    val dangerSoft: Color = danger.copy(alpha = 0.12f)
    val warningSoft: Color = warning.copy(alpha = 0.14f)
    val successSoft: Color = success.copy(alpha = 0.14f)

    // Translucent so the ambient glow shows through rather than being cut by flat grey; the
    // accent share keeps lines in the theme's hue.
    private val dividerTone: Color = lerp(text, accent, 0.15f)
    val divider: Color = dividerTone.copy(alpha = if (isDark) 0.10f else 0.08f)
    val dividerStrong: Color = dividerTone.copy(alpha = if (isDark) 0.15f else 0.16f)
    val dividerSoft: Color = dividerTone.copy(alpha = if (isDark) 0.06f else 0.05f)

    val panelTint: Color = panel.copy(alpha = 0.3f)
    val sectionBackground: Color = surface.copy(alpha = 0.4f)
    val selectedRow: Color = surface.copy(alpha = 0.7f)
}

fun darkColors(accent: AccentKey): SealbookColors {
    val background = Color(0xFF161616)
    return SealbookColors(
        isDark = true,
        background = background,
        panel = Color(0xFF1E1E1E),
        surface = Color(0xFF242424),
        elevated = Color(0xFF2A2A2A),
        line = Color(0xFF2C2C2C),
        lineLight = Color(0xFF363636),
        text = Color(0xFFECECEC),
        mute = Color(0xFF8F8F8F),
        danger = Color(0xFFD27A7A),
        warning = Color(0xFFE0B36A),
        success = Color(0xFF8FBF73),
        info = Color(0xFF74B3E3),
        onAccent = background,
        accent = Color(accent.base),
        accentDim = Color(accent.dim),
    )
}

fun lightColors(accent: AccentKey): SealbookColors = SealbookColors(
    isDark = false,
    background = Color(0xFFF4F4F2),
    panel = Color(0xFFFBFBFA),
    surface = Color(0xFFFFFFFF),
    elevated = Color(0xFFFFFFFF),
    line = Color(0xFFE3E3E0),
    lineLight = Color(0xFFD2D2CE),
    text = Color(0xFF1C1C1C),
    mute = Color(0xFF666666),
    danger = Color(0xFFB3403C),
    warning = Color(0xFF8F5C0A),
    success = Color(0xFF3D7A2C),
    info = Color(0xFF1F5F94),
    onAccent = Color(0xFFFFFFFF),
    accent = Color(accent.lightBase),
    accentDim = Color(accent.lightDim),
)

/**
 * Static rather than dynamic: the palette changes only when the theme mode or the
 * account's accent does, and a dynamic local would make every tinted composable a
 * read of mutable state.
 */
val LocalSealbookColors = staticCompositionLocalOf { darkColors(DEFAULT_ACCENT) }

// The palette as a call site sees it. Composable getters rather than constants, so the
// whole UI re-tints when the theme or accent changes without each call site naming either.

val Background: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.background
val Panel: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.panel
val Surface: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.surface
val Elevated: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.elevated

/** Desktop's translucent rules: [Divider] between rows, [DividerStrong] round fields and cards. */
val Divider: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.divider
val DividerStrong: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.dividerStrong
val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.text
val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.mute

/** [TextMuted] sunk towards the background, for placeholders and disabled text. */
val Faint: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.faint

val Danger: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.danger
val Warning: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.warning
val Success: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.success
val Info: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.info

val Accent: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.accent
val AccentDim: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.accentDim
val AccentGlow: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.accentGlow
val AccentRing: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.accentRing
val AccentSoft: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.accentSoft
val AccentFaint: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.accentFaint
val AccentLine: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.accentLine

/** Text and icons on a solid accent fill. */
val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalSealbookColors.current.onAccent

/** The default accent outside composition, for a value that is persisted. */
val AccentFallback = Color(DEFAULT_ACCENT.base)
