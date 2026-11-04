package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Tune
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

/**
 * The settings menu, laid out to match the web client's sections: account,
 * features, appearance, then one entry per enabled section. A section switched
 * off has no tab, so its entry is hidden rather than leading to a dead screen.
 */
@Composable
fun SettingsMenuScreen(
    onBack: () -> Unit,
    onAccountSettings: () -> Unit,
    onFeaturesSettings: () -> Unit,
    onAppearanceSettings: () -> Unit,
    onContactsSettings: () -> Unit,
    onCalendarSettings: () -> Unit,
    onNotesSettings: () -> Unit,
    onTasksSettings: () -> Unit,
    onBookmarksSettings: () -> Unit,
) {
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
                title = "Account",
                description = "Password, paired devices, fingerprint unlock, and account backup.",
                onClick = onAccountSettings
            )
            SettingsMenuButton(
                icon = Icons.Default.Tune,
                title = "Features",
                description = "Turn contacts, calendar, notes, bookmarks or tasks on or off.",
                onClick = onFeaturesSettings
            )
            SettingsMenuButton(
                icon = Icons.Default.Palette,
                title = "Appearance",
                description = "The accent colour this app and the web client use.",
                onClick = onAppearanceSettings
            )
            if (settings.isEnabled(FeatureKey.CONTACTS)) {
                SettingsMenuButton(
                    icon = Icons.Default.Contacts,
                    title = "Contacts",
                    description = "Detail level, import and export, address books, and phone sync.",
                    onClick = onContactsSettings
                )
            }
            if (settings.isEnabled(FeatureKey.CALENDAR)) {
                SettingsMenuButton(
                    icon = Icons.Default.CalendarMonth,
                    title = "Calendar",
                    description = "Time zone, and importing or exporting events.",
                    onClick = onCalendarSettings
                )
            }
            if (settings.isEnabled(FeatureKey.NOTES)) {
                SettingsMenuButton(
                    icon = Icons.AutoMirrored.Filled.StickyNote2,
                    title = "Notes",
                    description = "Import and export notes as Markdown or a JSON backup.",
                    onClick = onNotesSettings
                )
            }
            if (settings.isEnabled(FeatureKey.BOOKMARKS)) {
                SettingsMenuButton(
                    icon = Icons.Default.Bookmarks,
                    title = "Bookmarks",
                    description = "Import and export bookmarks as a JSON backup.",
                    onClick = onBookmarksSettings
                )
            }
            if (settings.isEnabled(FeatureKey.TASKS)) {
                SettingsMenuButton(
                    icon = Icons.Default.Checklist,
                    title = "Tasks",
                    description = "Import and export tasks as a Sealbook task file.",
                    onClick = onTasksSettings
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
