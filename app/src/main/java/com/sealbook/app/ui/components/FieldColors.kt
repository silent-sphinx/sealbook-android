package com.sealbook.app.ui.components

import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.AccentDim
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.Line
import com.sealbook.app.ui.theme.TextPrimary

/**
 * The colours of every outlined text field in the app, so a field looks the
 * same in a sheet, a dialog or a settings card: an inset well on the panel
 * with an accent edge while focused.
 */
@Composable
fun sealbookFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AccentDim,
    unfocusedBorderColor = Line,
    focusedContainerColor = Background,
    unfocusedContainerColor = Background,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = Accent,
)
