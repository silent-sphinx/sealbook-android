package com.sealbook.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sealbook.app.R

@OptIn(ExperimentalTextApi::class)
private fun inter(weight: FontWeight) = Font(
    R.font.inter,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

/** The web's `--font-sans`, at the four weights it loads. */
val Inter = FontFamily(
    inter(FontWeight.Normal),
    inter(FontWeight.Medium),
    inter(FontWeight.SemiBold),
    inter(FontWeight.Bold),
)

/** Tailwind's `tracking-tight`. */
private val Tight = (-0.025).em

private fun style(size: Int, line: TextUnit, weight: FontWeight, tracking: TextUnit = 0.sp) = TextStyle(
    fontFamily = Inter,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line,
    letterSpacing = tracking,
)

/** Sizes from the web's Tailwind scale: base 16, sm 14, xs 12, and the 11px label. */
val SealbookTypography = Typography(
    displayLarge = style(48, 56.sp, FontWeight.SemiBold, Tight),
    displayMedium = style(40, 48.sp, FontWeight.SemiBold, Tight),
    displaySmall = style(36, 40.sp, FontWeight.SemiBold, Tight),
    headlineLarge = style(30, 36.sp, FontWeight.SemiBold, Tight),
    headlineMedium = style(28, 36.sp, FontWeight.SemiBold, Tight),
    headlineSmall = style(24, 32.sp, FontWeight.SemiBold, Tight),
    titleLarge = style(18, 28.sp, FontWeight.SemiBold, Tight),
    titleMedium = style(16, 24.sp, FontWeight.SemiBold, Tight),
    titleSmall = style(14, 20.sp, FontWeight.SemiBold),
    bodyLarge = style(15, 22.sp, FontWeight.Normal),
    bodyMedium = style(14, 20.sp, FontWeight.Normal),
    bodySmall = style(12, 16.sp, FontWeight.Normal),
    labelLarge = style(14, 20.sp, FontWeight.Medium),
    labelMedium = style(12, 16.sp, FontWeight.Medium),
    labelSmall = style(11, 16.sp, FontWeight.Medium),
)

/**
 * The default text style. Its line height is relative so a Text that only sets
 * fontSize gets a line to match. Kept out of [SealbookTypography], whose styles
 * Material interpolates between, which needs the same unit on both sides.
 */
val DefaultTextStyle = SealbookTypography.bodyLarge.copy(lineHeight = 1.4.em)
