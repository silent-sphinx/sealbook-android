package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.ui.theme.Warning

/**
 * Says the account owes a key rotation, in core's words, until it is done.
 *
 * Not dismissible: the server refuses every write while it is owed, so a saved
 * item that quietly fails is worse than a line that stays. The fix is in Settings,
 * under the recovery phrase.
 */
@Composable
fun RotationOwedBanner(session: Session) {
    val message = session.rotationOwedMessage() ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Warning.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = Warning, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "$message Open Settings and replace the key under Recovery phrase.",
            color = TextPrimary,
            fontSize = FontSize.Caption,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
    }
}
