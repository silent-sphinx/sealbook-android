package com.sealbook.app.ui.components

import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.foundation.text.selection.TextSelectionColors
import com.sealbook.app.ui.theme.SealbookTheme

/**
 * The colours of every outlined text field in the app, so a field looks the
 * same in a sheet, a dialog or a settings card: an inset well on the panel
 * with an accent edge while focused.
 */
@Composable
fun sealbookFieldColors(): TextFieldColors {
    val colors = SealbookTheme.colors
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.accentDim,
        unfocusedBorderColor = colors.dividerStrong,
        disabledBorderColor = colors.divider,
        focusedContainerColor = colors.background,
        unfocusedContainerColor = colors.background,
        disabledContainerColor = colors.background,
        focusedTextColor = colors.text,
        unfocusedTextColor = colors.text,
        disabledTextColor = colors.mute,
        focusedPlaceholderColor = colors.faint,
        unfocusedPlaceholderColor = colors.faint,
        focusedLabelColor = colors.accent,
        unfocusedLabelColor = colors.mute,
        cursorColor = colors.accent,
        selectionColors = TextSelectionColors(handleColor = colors.accent, backgroundColor = colors.accentSoft),
    )
}
