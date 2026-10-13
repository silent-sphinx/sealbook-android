package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.ui.theme.*

/**
 * The header both main screens wear.
 *
 * Contacts and calendar are sibling tabs, so their chrome has to be identical
 * rather than merely similar — and two copies of it drifted apart almost
 * immediately, down to different icon sizes and a stray box border on one of
 * them. One composable, and the metrics below are the only ones there are.
 *
 * [content] is for whatever a screen needs under the identity row, such as the
 * calendar's period navigation; the closing divider is drawn after it, so the
 * whole header reads as one block whether or not a screen uses it.
 */
@Composable
fun SealbookTopBar(
    title: String,
    username: String,
    modifier: Modifier = Modifier,
    offline: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Background)
            .statusBarsPadding(),
    ) {
        // The glowing accent rule the web client puts above its header.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Accent.copy(alpha = 0.6f), Accent, Accent.copy(alpha = 0.6f))
                    )
                )
        )

        // Keeps the primary controls visible together on narrow screens.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    letterSpacing = (-0.3).sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "@$username",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                    // Says why nothing can be saved, rather than leaving the
                    // first failed write to explain it.
                    if (offline) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "offline, read only",
                            style = MaterialTheme.typography.labelSmall,
                            color = Danger,
                        )
                    }
                }
            }
            actions()
        }

        content()
        HorizontalDivider(thickness = 1.dp, color = Line)
    }
}

/** One icon in the header's action row. */
@Composable
fun SealbookTopBarAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(38.dp)) {
        Icon(icon, contentDescription = contentDescription, tint = TextMuted, modifier = Modifier.size(19.dp))
    }
}

/**
 * Refresh, which becomes a spinner while the vault is being read.
 *
 * The spinner takes the icon's place rather than sitting beside it, so the
 * action row does not shift sideways every time a read starts.
 */
@Composable
fun SealbookRefreshAction(busy: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(38.dp)) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(17.dp), color = Accent, strokeWidth = 2.dp)
        } else {
            Icon(
                Icons.Default.Refresh,
                contentDescription = "Refresh vault",
                tint = TextMuted,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/** Locks the vault. The one filled control in the header, because it ends the session. */
@Composable
fun SealbookLockButton(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = TextPrimary),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
        modifier = Modifier.height(32.dp),
    ) {
        Text("Lock", fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}
