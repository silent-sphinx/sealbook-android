package com.sealbook.app.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.sealbook.app.ui.theme.*

/** The one small uppercase heading every list and form section uses. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = TextMuted) {
    Text(
        text = text,
        color = color,
        fontSize = FontSize.Caption,
        fontWeight = FontWeight.Medium,
        modifier = modifier,
    )
}
