package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.ui.theme.*

@Composable
fun SettingsMenuScreen(
    onBack: () -> Unit,
    onAccountSettings: () -> Unit,
    onAppearanceSettings: () -> Unit,
    onContactsSettings: () -> Unit,
    onCalendarSettings: () -> Unit,
    onNotesSettings: () -> Unit,
) {
    // A section switched off has no tab, so its settings entry would lead
    // somewhere the account has said it does not use.
    val settings by AccountSettingsStore.settings.collectAsState()
    Scaffold(
        containerColor = Background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(Background)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Text("Settings", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SettingsMenuButton(
                icon = Icons.Default.Person,
                title = "Account Settings",
                description = "Password, device authorization, and account security.",
                onClick = onAccountSettings
            )
            SettingsMenuButton(
                icon = Icons.Default.Palette,
                title = "Appearance and Sections",
                description = "Accent colour, which sections you use, and how much of a contact to show.",
                onClick = onAppearanceSettings
            )
            if (settings.isEnabled(FeatureKey.CONTACTS)) {
                SettingsMenuButton(
                    icon = Icons.Default.Contacts,
                    title = "Contacts Settings",
                    description = "Import, export, organize, and sync your contacts.",
                    onClick = onContactsSettings
                )
            }
            if (settings.isEnabled(FeatureKey.CALENDAR)) {
                SettingsMenuButton(
                    icon = Icons.Default.CalendarMonth,
                    title = "Calendar Settings",
                    description = "Import and export calendars and events.",
                    onClick = onCalendarSettings
                )
            }
            if (settings.isEnabled(FeatureKey.NOTES)) {
                SettingsMenuButton(
                    icon = Icons.AutoMirrored.Filled.StickyNote2,
                    title = "Notes Settings",
                    description = "Notebooks, and importing or exporting notes as Markdown.",
                    onClick = onNotesSettings
                )
            }
        }
    }
}

@Composable
private fun SettingsMenuButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = Accent)
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(title, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(description, color = TextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
