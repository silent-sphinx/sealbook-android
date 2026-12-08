package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

/**
 * A group of related content on the page, after desktop's overview card: a faint
 * panel tint and a hairline, so the ambient glow still shows through it.
 */
@Composable
fun SbCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = SealbookTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Radius.Md)
            .background(colors.panelTint)
            .border(1.dp, colors.divider, Radius.Md)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

/** A card's title row: an optional glyph, the title, and an optional trailing action. */
@Composable
fun SbCardHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = Space.Lg, end = Space.Md, top = Space.Md, bottom = Space.Xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(IconSize.Sm))
            Spacer(Modifier.width(Space.Sm))
        }
        Text(
            title,
            color = TextPrimary,
            fontSize = FontSize.Small,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}
