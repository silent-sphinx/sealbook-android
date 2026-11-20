package com.sealbook.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.ui.theme.*
import kotlinx.coroutines.launch

/**
 * The header both main screens wear.
 *
 * Contacts and calendar are sibling tabs, so their chrome has to be identical
 * rather than merely similar — and two copies of it drifted apart almost
 * immediately, down to different icon sizes and a stray box border on one of
 * them. One composable, and the metrics below are the only ones there are.
 *
 * [content] is for whatever a screen needs under the title row, such as the
 * calendar's period navigation; the closing divider is drawn after it, so the
 * whole header reads as one block whether or not a screen uses it.
 */
@Composable
fun SealbookTopBar(
    title: String,
    modifier: Modifier = Modifier,
    /** Shows the session's connection and sync state under the title. */
    session: Session? = null,
    divider: Boolean = true,
    /** Swaps the accent rule for a progress sweep while the vault is being read. */
    busy: Boolean = false,
    /** Adds a back arrow before the title, for screens reached from another. */
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Background)
            .statusBarsPadding(),
    ) {
        // The glowing accent rule the web client puts above its header. It
        // doubles as the refresh indicator so the action row never has to shift.
        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = Accent,
                trackColor = AccentSoft,
            )
        } else {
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
        }

        // Keeps the primary controls visible together on narrow screens. The
        // scale is capped so a large system font cannot push them off.
        CappedFontScale { Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Control.TopBar)
                .padding(start = if (onBack == null) Space.Lg else Space.Xs, end = Space.Xs),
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    letterSpacing = (-0.3).sp,
                )
                if (session != null) SyncStatus(session)
            }
            actions()
        } }

        content()
        if (divider) HorizontalDivider(thickness = 1.dp, color = Line)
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
 * The header's overflow menu, the same on every screen.
 *
 * Screen-specific entries come first through [items], then Refresh, Trash,
 * Settings and, after a rule, Lock. Lock sits last and apart because it ends
 * the session, which does not earn it a filled button on every screen.
 * [highlighted] tints the icon while one of the entries is a filter that is
 * switched on.
 */
@Composable
fun SealbookMoreAction(
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onLock: () -> Unit,
    highlighted: Boolean = false,
    /** Adds a Trash entry, opening this tab's trash. */
    onTrash: (() -> Unit)? = null,
    items: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                Icons.Default.MoreVert,
                contentDescription = "More",
                tint = if (highlighted) Accent else TextMuted,
                modifier = Modifier.size(IconSize.Md),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Elevated) {
            items { open = false }
            SealbookMenuItem("Refresh vault", icon = Icons.Default.Refresh) {
                open = false
                onRefresh()
            }
            if (onTrash != null) {
                SealbookMenuItem("Trash", icon = Icons.Default.Delete) {
                    open = false
                    onTrash()
                }
            }
            SealbookMenuItem("Settings", icon = Icons.Default.Settings) {
                open = false
                onSettings()
            }
            HorizontalDivider(color = Line)
            SealbookMenuItem("Lock", icon = Icons.Default.Lock) {
                open = false
                onLock()
            }
        }
    }
}

/** One entry in [SealbookMoreAction]; [checked] adds a tick for a toggle. */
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

/** Offline and queued counts under the title, the refused writes, and the flush's notices. */
@Composable
private fun SyncStatus(session: Session) {
    val repository = remember(session) { VaultStore.of(session) }
    val state by repository.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reviewing by remember { mutableStateOf(false) }

    LaunchedEffect(repository) {
        repository.notices.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    val waiting = if (state.pending > 0) "${state.pending} waiting to sync" else null
    val line = when {
        state.offline -> listOfNotNull("offline", waiting).joinToString(", ")
        else -> waiting
    }
    if (line != null) {
        Text(
            text = line,
            style = MaterialTheme.typography.labelSmall,
            color = if (state.offline) Danger else TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (state.failed.isNotEmpty()) {
        Text(
            text = "${state.failed.size} couldn't sync, tap to review",
            style = MaterialTheme.typography.labelSmall,
            color = Danger,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { reviewing = true },
        )
    }
    if (reviewing && state.failed.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { reviewing = false },
            title = { Text("Changes that couldn't sync") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "The server refused these, so they are kept on this device only.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    state.failed.forEach { entry ->
                        Text(
                            "${if (entry.write.tombstone) "Delete" else "Edit"}: ${entry.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    reviewing = false
                    scope.launch { repository.retryFailed() }
                }) { Text("Try again") }
            },
            dismissButton = {
                TextButton(onClick = {
                    reviewing = false
                    scope.launch { repository.discardFailed(state.failed.map { it.write.id }) }
                }) { Text("Discard") }
            },
        )
    }
}
