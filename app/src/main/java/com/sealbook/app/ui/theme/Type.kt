package com.sealbook.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sealbook.app.R

@OptIn(ExperimentalTextApi::class)
private fun variable(file: Int, weight: FontWeight, style: FontStyle = FontStyle.Normal) = Font(
    file,
    weight = weight,
    style = style,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

private fun textFamily(upright: Int, italic: Int) = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).flatMap {
        listOf(variable(upright, it), variable(italic, it, FontStyle.Italic))
    },
)

/** The web's `--font-sans`, at the four weights it loads. */
val Inter = textFamily(R.font.inter, R.font.inter_italic)

/** Desktop's `note-font`: Inter whose own lines are [NOTE_LINE] times its size. */
private val SealbookText = textFamily(R.font.sealbook_text, R.font.sealbook_text_italic)

/** Desktop's `mono-font`, for code in notes. */
val JetBrainsMono = FontFamily(
    variable(R.font.jetbrains_mono, FontWeight.Normal),
    variable(R.font.jetbrains_mono, FontWeight.Bold),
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

/** Desktop's scale (`ui/theme.slint`): 11 label, 12 caption, 13 dense, 15 body and title, 20 large, 26 display; 17 headline is phone-only. */
val SealbookTypography = Typography(
    displayLarge = style(26, 34.sp, FontWeight.SemiBold, Tight),
    displayMedium = style(26, 34.sp, FontWeight.SemiBold, Tight),
    displaySmall = style(26, 34.sp, FontWeight.SemiBold, Tight),
    headlineLarge = style(20, 28.sp, FontWeight.SemiBold, Tight),
    headlineMedium = style(20, 28.sp, FontWeight.SemiBold, Tight),
    headlineSmall = style(17, 24.sp, FontWeight.SemiBold, Tight),
    titleLarge = style(17, 24.sp, FontWeight.SemiBold, Tight),
    titleMedium = style(15, 22.sp, FontWeight.SemiBold, Tight),
    titleSmall = style(13, 20.sp, FontWeight.SemiBold),
    bodyLarge = style(15, 22.sp, FontWeight.Normal),
    bodyMedium = style(15, 22.sp, FontWeight.Normal),
    bodySmall = style(12, 16.sp, FontWeight.Normal),
    labelLarge = style(13, 20.sp, FontWeight.Medium),
    labelMedium = style(12, 16.sp, FontWeight.Medium),
    labelSmall = style(11, 16.sp, FontWeight.Medium),
)

/**
 * The default text style. Its line height is relative so a Text that only sets
 * fontSize gets a line to match. Kept out of [SealbookTypography], whose styles
 * Material interpolates between, which needs the same unit on both sides.
 */
val DefaultTextStyle = SealbookTypography.bodyLarge.copy(lineHeight = 1.4.em)

/** The line height built into [SealbookText], as a share of its size. */
const val NOTE_LINE = 1.6f

/**
 * What a note is set in. It leaves the line height to the font, so that lines of
 * different sizes can share a paragraph: Compose draws an empty line wherever a
 * paragraph style ends at a newline.
 */
val NoteTextStyle = TextStyle(fontFamily = SealbookText, fontSize = 15.sp)

/** The type scale as named sizes, for the many places that set only a size. */
object FontSize {
    /** Counts, badges, eyebrows. */
    val Label = 11.sp

    /** Secondary text. */
    val Caption = 12.sp

    /** Buttons, chips, segmented controls and other dense controls, as on desktop. */
    val Small = 13.sp

    /** The UI base: rows and fields. */
    val Body = 15.sp

    /** Pane, sheet and dialog titles. */
    val Title = 15.sp

    /** Detail titles. */
    val Headline = 17.sp

    /** A contact's name. */
    val Large = 20.sp

    /** Hero text. */
    val Display = 26.sp
}
