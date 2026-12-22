package com.sealbook.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.storage.ScreenshotStore
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

@Composable
fun ScreenshotSection() {
    val allowed by ScreenshotStore.allowed.collectAsState()

    SettingsSection {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Screenshot, contentDescription = null, tint = Accent)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Allow screenshots", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Also allows screen recording and casting. Recovery words, pairing codes and " +
                        "password pages stay blocked. Kept on this device only.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                modifier = Modifier.semantics { contentDescription = "Allow screenshots" },
                checked = allowed,
                onCheckedChange = ScreenshotStore::save,
            )
        }
    }
}
