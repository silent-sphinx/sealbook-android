package com.sealbook.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.sealbook.app.data.model.AccentKey
import com.sealbook.app.data.model.DEFAULT_ACCENT

// Exact Sealbook Web UI Design Tokens (from sealbook-web/src/index.css)
val Background = Color(0xFF161616)
val Panel = Color(0xFF1E1E1E)
val Surface = Color(0xFF242424)
val Elevated = Color(0xFF2A2A2A)
val Line = Color(0xFF2C2C2C)
val LineLight = Color(0xFF363636)
val TextPrimary = Color(0xFFECECEC)
val TextMuted = Color(0xFF8F8F8F)
val Danger = Color(0xFFD27A7A)
val Success = Color(0xFF73DACA)

// The notes tokens (`--color-note`, `--color-note-new`): pending saves and the clean-save dot.
val NoteGold = Color(0xFFE0AF68)
val NoteGreen = Color(0xFF9ECE6A)

/**
 * The four accent tints, which the account's chosen accent resolves to.
 *
 * `dim` is stored per accent rather than derived: it backs focus borders, where
 * an evenly darkened base reads as muddy against [Panel]. The glow and ring are
 * mixed from the base, which needs no second constant.
 */
data class AccentPalette(
    val base: Color,
    val dim: Color,
    val glow: Color,
    val ring: Color,
)

fun accentPalette(accent: AccentKey): AccentPalette {
    val base = Color(accent.base)
    return AccentPalette(
        base = base,
        dim = Color(accent.dim),
        glow = base.copy(alpha = 0.08f),
        ring = base.copy(alpha = 0.25f),
    )
}

/**
 * Static rather than dynamic: the accent changes once, when the settings object
 * is read, and a dynamic local would make every accent-tinted composable in the
 * tree a read of mutable state.
 */
val LocalAccentPalette = staticCompositionLocalOf { accentPalette(DEFAULT_ACCENT) }

/**
 * The accent as a call site sees it. A composable getter rather than a constant,
 * so the whole UI re-tints when the account's accent changes without each of the
 * call sites naming the setting.
 */
val Accent: Color
    @Composable @ReadOnlyComposable get() = LocalAccentPalette.current.base

val AccentDim: Color
    @Composable @ReadOnlyComposable get() = LocalAccentPalette.current.dim

val AccentGlow: Color
    @Composable @ReadOnlyComposable get() = LocalAccentPalette.current.glow

val AccentRing: Color
    @Composable @ReadOnlyComposable get() = LocalAccentPalette.current.ring

/** The default accent outside composition, for a value that is persisted. */
val AccentFallback = Color(DEFAULT_ACCENT.base)
