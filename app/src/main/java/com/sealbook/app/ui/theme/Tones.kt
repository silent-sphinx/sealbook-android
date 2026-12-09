package com.sealbook.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.sealbook.app.data.model.AccentKey

/** WCAG's minimum for graphics and large text; tones are outlines, fills and badges. */
private const val MIN_TONE_CONTRAST = 3.0

private val LightBackground = Color(0xFFF4F4F2)

fun contrast(a: Color, b: Color): Double {
    val (la, lb) = a.luminance().toDouble() to b.luminance().toDouble()
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

/**
 * A stored colour (an address book's, a calendar's) is a pastel picked for the dark
 * theme. On the light theme it is darkened toward black in 5% steps, keeping its hue,
 * until it stands out from the page; one that already does is left alone. Desktop's
 * `display::tone_on_surface`.
 */
fun toneOnSurface(tone: Color, dark: Boolean): Color {
    if (dark) return tone
    for (step in 0..20) {
        val keep = 1f - step * 0.05f
        val candidate = Color(red = tone.red * keep, green = tone.green * keep, blue = tone.blue * keep)
        if (contrast(candidate, LightBackground) >= MIN_TONE_CONTRAST) return candidate
    }
    return Color.Black
}

/** An accent's swatch as the current theme draws it: the light pair on a light page. */
fun accentSwatch(accent: AccentKey, dark: Boolean): Color = Color(if (dark) accent.base else accent.lightBase)

/** The darker end of an accent's swatch gradient, from the same pair as [accentSwatch]. */
fun accentSwatchDim(accent: AccentKey, dark: Boolean): Color = Color(if (dark) accent.dim else accent.lightDim)
