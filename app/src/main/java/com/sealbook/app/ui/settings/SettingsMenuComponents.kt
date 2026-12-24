package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.ui.components.SectionLabel
import com.sealbook.app.ui.contacts.initialsOf
import com.sealbook.app.ui.theme.*

/** Identity card at the top of a settings menu. Tappable only when [onClick] is set. */
@Composable
internal fun AccountHeader(
    username: String,
    server: String,
    caption: String,
    onClick: (() -> Unit)? = null,
) {
    val settings by AccountSettingsStore.settings.collectAsState()
    val shape = Radius.Lg
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Panel)
            .border(1.dp, DividerStrong, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(AccentRing),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initialsOf(settings.displayName ?: username),
                color = Accent,
                fontSize = FontSize.Large,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                username,
                color = TextPrimary,
                fontSize = FontSize.Headline,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(server, color = TextMuted, fontSize = FontSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(modifier = Modifier.height(2.dp))
            Text(caption, color = Accent, fontSize = FontSize.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onClick != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextMuted)
        }
    }
}

@Composable
internal fun MenuGroupLabel(text: String) {
    SectionLabel(text, Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
}

@Composable
internal fun MenuGroup(content: @Composable ColumnScope.() -> Unit) {
    val shape = Radius.Lg
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Panel)
            .border(1.dp, DividerStrong, shape),
        content = content,
    )
}

@Composable
internal fun MenuDivider() {
    // Inset to start under the title, so the icon column reads as one strip.
    HorizontalDivider(color = Divider, thickness = 1.dp, modifier = Modifier.padding(start = 68.dp))
}

@Composable
internal fun MenuRow(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit,
    tint: Color = Accent,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(Radius.Md)
                .background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = if (tint == Danger) Danger else TextPrimary,
                fontSize = FontSize.Title,
                fontWeight = FontWeight.Medium,
            )
            Text(description, color = TextMuted, fontSize = FontSize.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
        Spacer(modifier = Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextMuted)
    }
}

@Composable
internal fun TrailingText(text: String) {
    Text(text, color = TextMuted, fontSize = FontSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
