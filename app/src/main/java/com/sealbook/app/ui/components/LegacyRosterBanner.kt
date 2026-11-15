package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import uniffi.sealbook_core.legacyRosterMessage

/**
 * Dismissed once for every vault screen, until the app is next started: the
 * warning is about the account, not the screen, and the fix is in Settings.
 */
private object LegacyRosterNotice {
    var dismissed by mutableStateOf(false)
}

/**
 * Warns that this account's roster predates key commitments, so the vault key
 * this device holds was checked by the roster's MAC alone. Generating a new
 * recovery phrase replaces the roster with one that commits to the key.
 */
@Composable
fun LegacyRosterBanner(session: Session) {
    if (!session.rosterLacksKeyCommitment || session.recoveryPending || LegacyRosterNotice.dismissed) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Danger.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = Danger, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = legacyRosterMessage(), color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = { LegacyRosterNotice.dismissed = true }, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
    }
}
