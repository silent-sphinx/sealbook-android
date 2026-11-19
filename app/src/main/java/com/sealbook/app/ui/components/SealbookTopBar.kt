package com.sealbook.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
                .padding(horizontal = 10.dp, vertical = 2.dp),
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
                if (session != null) SyncStatus(session)
            }
            actions()
        }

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
        Icon(icon, contentDescription = contentDescription, tint = TextMuted, modifier = Modifier.size(19.dp))
    }
}

/**
 * The header's overflow menu, ending in Settings on every screen.
 *
 * [items] gets a dismiss callback for screen-specific entries. [highlighted]
 * tints the icon while one of them is a filter that is switched on.
 */
@Composable
fun SealbookMoreAction(
    onSettings: () -> Unit,
    highlighted: Boolean = false,
    /** Adds a Trash entry above Settings, opening this tab's trash. */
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
                modifier = Modifier.size(19.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Elevated) {
            items { open = false }
            if (onTrash != null) {
                SealbookMenuItem("Trash") {
                    open = false
                    onTrash()
                }
            }
            SealbookMenuItem("Settings") {
                open = false
                onSettings()
            }
        }
    }
}

/** One entry in [SealbookMoreAction]; [checked] adds a tick for a toggle. */
@Composable
fun SealbookMenuItem(label: String, checked: Boolean? = null, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = TextPrimary, fontSize = 13.sp) },
        trailingIcon = if (checked == true) {
            { Icon(Icons.Default.Check, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp)) }
        } else null,
        modifier = if (checked == null) Modifier else Modifier.semantics { stateDescription = if (checked) "On" else "Off" },
        onClick = onClick,
    )
}

/**
 * Refresh, which becomes a spinner while the vault is being read.
 *
 * The spinner takes the icon's place rather than sitting beside it, so the
 * action row does not shift sideways every time a read starts.
 */
@Composable
fun SealbookRefreshAction(busy: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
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
        Text("Lock", fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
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
        )
    }
    if (state.failed.isNotEmpty()) {
        Text(
            text = "${state.failed.size} couldn't sync, tap to review",
            style = MaterialTheme.typography.labelSmall,
            color = Danger,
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
