package com.sealbook.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.ui.contacts.ContactAvatar
import com.sealbook.app.ui.shell.SyncTone
import com.sealbook.app.ui.shell.syncSummary
import com.sealbook.app.ui.theme.*

/** The signed-in account, for the avatar every section's header ends with. */
class ShellAccount(val session: Session, val onOpen: () -> Unit)

val LocalShellAccount = staticCompositionLocalOf<ShellAccount?> { null }

/**
 * The header every screen wears: title on the left, the screen's own actions,
 * then the account avatar on a section screen. It is transparent so the shell's
 * glow shows through.
 *
 * [content] is for whatever a screen needs under the title row, such as the
 * calendar's period navigation.
 */
@Composable
fun SealbookTopBar(
    title: String,
    modifier: Modifier = Modifier,
    /** A quieter line under the title, such as Home's date. */
    subtitle: String? = null,
    /** Home's greeting size rather than a section title. */
    large: Boolean = false,
    /** Makes the title a picker, such as the address books, with a chevron after it. */
    onTitleClick: (() -> Unit)? = null,
    /** A count shown beside a picker title. */
    titleCount: Int? = null,
    divider: Boolean = false,
    /** Shows a thin accent sweep at the top while the vault is being read. */
    busy: Boolean = false,
    /** Adds a back arrow before the title, for screens reached from another. */
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val account = LocalShellAccount.current
    Column(modifier = modifier.fillMaxWidth().statusBarsPadding()) {
        // Always 2dp tall, so the title row never shifts when a load starts.
        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = Accent,
                trackColor = Color.Transparent,
            )
        } else {
            Spacer(Modifier.height(2.dp))
        }

        // Capped so a large system font cannot push the actions off a narrow screen.
        CappedFontScale { Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Control.TopBar)
                .padding(start = if (onBack == null) Space.Xl else Space.Xs, end = Space.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary,
                        modifier = Modifier.size(IconSize.Md),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f).padding(vertical = if (subtitle != null) Space.Sm else 0.dp)) {
                Row(
                    modifier = if (onTitleClick != null) {
                        Modifier
                            .clip(Radius.Sm)
                            .clickable(role = Role.Button, onClickLabel = "Change", onClick = onTitleClick)
                            .heightIn(min = 44.dp)
                    } else {
                        Modifier
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        fontSize = if (large) 26.sp else 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (titleCount != null) CountBadge(titleCount)
                    if (onTitleClick != null) {
                        Icon(Icons.Default.ExpandMore, contentDescription = null, tint = TextMuted, modifier = Modifier.size(IconSize.Sm))
                    }
                }
                if (subtitle != null) {
                    Text(subtitle, color = TextMuted, fontSize = FontSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            actions()
            if (account != null && onBack == null) AccountButton(account)
        } }

        content()
        if (divider) HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.divider)
    }
}

/** The account avatar, with a dot for the sync state; it opens the More sheet. */
@Composable
private fun AccountButton(account: ShellAccount) {
    val state by remember(account.session) { VaultStore.of(account.session) }.state.collectAsState()
    val summary = syncSummary(state)
    val dot = when (summary.tone) {
        SyncTone.Synced -> Success
        SyncTone.Busy -> Accent
        SyncTone.Waiting -> Warning
        SyncTone.Problem -> Danger
    }
    val settings by AccountSettingsStore.settings.collectAsState()
    IconButton(
        onClick = account.onOpen,
        modifier = Modifier.semantics { stateDescription = summary.label },
    ) {
        Box {
            ContactAvatar(name = settings.displayName ?: account.session.state.username, avatar = null, size = 30.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(11.dp)
                    .border(2.dp, Background, CircleShape)
                    .padding(2.dp)
                    .background(dot, CircleShape),
            )
        }
    }
}

/** One icon in the header's action row. */
@Composable
fun SealbookTopBarAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = contentDescription, tint = TextMuted, modifier = Modifier.size(IconSize.Md))
    }
}

/**
 * An overflow menu for a screen's own entries. Refresh, Trash, Settings and Lock
 * live in the More sheet. [highlighted] tints the icon while one of the entries is
 * a filter that is switched on.
 */
@Composable
fun SealbookMoreAction(
    highlighted: Boolean = false,
    items: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                Icons.Default.MoreVert,
                contentDescription = "More options",
                tint = if (highlighted) Accent else TextMuted,
                modifier = Modifier.size(IconSize.Md),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items { open = false }
        }
    }
}

/** One entry in a header menu; [checked] adds a tick for a toggle. */
@Composable
fun SealbookMenuItem(
    label: String,
    checked: Boolean? = null,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label, color = TextPrimary, fontSize = FontSize.Body) },
        leadingIcon = icon?.let {
            { Icon(it, contentDescription = null, tint = TextMuted, modifier = Modifier.size(IconSize.Sm)) }
        },
        trailingIcon = if (checked == true) {
            { Icon(Icons.Default.Check, contentDescription = null, tint = Accent, modifier = Modifier.size(IconSize.Sm)) }
        } else null,
        modifier = if (checked == null) Modifier else Modifier.semantics { stateDescription = if (checked) "On" else "Off" },
        onClick = onClick,
    )
}
