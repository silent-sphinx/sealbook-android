package com.sealbook.app.ui.settings

import androidx.compose.runtime.getValue
import com.sealbook.app.ui.theme.FontSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.storage.AutoLockStore
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.viewmodel.AuthViewModel

@Composable
fun AutoLockSection(authViewModel: AuthViewModel) {
    val uiState by authViewModel.uiState.collectAsState()

    SettingsSection {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = Accent)
            Spacer(modifier = Modifier.width(10.dp))
            Text("Auto-lock", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "Lock the vault after this long without a touch, whether the app is open or in the " +
                "background. Kept on this device only.",
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Column(modifier = Modifier.selectableGroup()) {
            AutoLockStore.OPTIONS.forEach { minutes ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = uiState.autoLockMinutes == minutes,
                            role = Role.RadioButton,
                            onClick = { authViewModel.setAutoLockMinutes(minutes) },
                        )
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = uiState.autoLockMinutes == minutes,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                    )
                    Text(AutoLockStore.label(minutes), color = TextPrimary, fontSize = FontSize.Body)
                }
            }
        }
    }
}
