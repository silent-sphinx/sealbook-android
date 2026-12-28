package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.ui.theme.toneOnSurface

/**
 * A small label in a collection's colour, such as the address book or calendar an
 * item belongs to. In light mode the stored pastel is darkened until it reads.
 */
@Composable
fun Tag(text: String, modifier: Modifier = Modifier, tone: Color = Accent) {
    val ink = toneOnSurface(tone, SealbookTheme.colors.isDark)
    Text(
        text = text,
        color = ink,
        fontSize = FontSize.Label,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(Radius.Sm)
            .background(ink.copy(alpha = 0.08f))
            .border(1.dp, ink.copy(alpha = 0.35f), Radius.Sm)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/** A quiet count beside a title or a filter, such as the contacts in a book. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    Text(
        text = count.toString(),
        color = TextMuted,
        fontSize = FontSize.Label,
        modifier = modifier
            .clip(Radius.Sm)
            .background(TextPrimary.copy(alpha = 0.06f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * A pill that switches a filter on or off: outlined when off, an accent-soft fill
 * when on. 32dp drawn, with the full touch target around it.
 */
@Composable
fun SbChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    dot: Color? = null,
) {
    Chip(
        text = text,
        selected = selected,
        ink = if (selected) SealbookTheme.colors.accent else SealbookTheme.colors.text,
        modifier = modifier,
        action = Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() }),
        icon = icon,
        dot = dot,
    )
}

/** An outlined [SbChip] that is a button, or without an [onClick] only a label. */
@Composable
fun SbChipButton(
    text: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onClickLabel: String? = null,
    ink: Color = TextPrimary,
    icon: ImageVector? = null,
) {
    Chip(
        text = text,
        selected = false,
        ink = ink,
        modifier = modifier,
        action = if (onClick == null) Modifier else Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick),
        icon = icon,
    )
}

@Composable
private fun Chip(
    text: String,
    selected: Boolean,
    ink: Color,
    modifier: Modifier,
    action: Modifier,
    icon: ImageVector? = null,
    dot: Color? = null,
) {
    val colors = SealbookTheme.colors
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(32.dp)
            .clip(Radius.Full)
            .then(
                if (selected) {
                    Modifier.background(colors.accentSoft)
                } else {
                    Modifier.border(1.dp, colors.dividerStrong, Radius.Full)
                },
            )
            .then(action)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dot != null) {
            Row(Modifier.size(8.dp).clip(Radius.Full).background(dot)) {}
        }
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (selected) colors.accent else colors.mute, modifier = Modifier.size(IconSize.Sm))
        }
        Text(
            text = text,
            color = ink,
            fontSize = FontSize.Caption,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
