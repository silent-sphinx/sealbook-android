package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
    username: String,
    server: String,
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AccountHeader(
                username = username,
                server = server,
                caption = "Password, devices, unlock and backup",
                onClick = onAccountSettings,
            )

            MenuGroupLabel("General")
            MenuGroup {
                MenuRow(
                    icon = Icons.Default.Tune,
                    title = "Features",
                    description = "Choose which sections appear",
                    trailing = {
                        TrailingText("${settings.enabled.size} of ${FeatureKey.entries.size} on")
                    },
                    onClick = onFeaturesSettings,
                )
                MenuDivider()
                MenuRow(
                    icon = Icons.Default.Palette,
                    title = "Appearance",
                    description = "Accent colour, shared with the web client",
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TrailingText(settings.accent.label)
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(settings.accent.base))
                            )
                        }
                    },
                    onClick = onAppearanceSettings,
                )
            }

            val sections = buildList {
                if (settings.isEnabled(FeatureKey.CONTACTS)) add(
                    MenuEntry(Icons.Default.Contacts, "Contacts", "Address books, phone sync, import and export", onContactsSettings)
                )
                if (settings.isEnabled(FeatureKey.CALENDAR)) add(
                    MenuEntry(Icons.Default.CalendarMonth, "Calendar", "Time zone, import and export", onCalendarSettings)
                )
                if (settings.isEnabled(FeatureKey.NOTES)) add(
                    MenuEntry(Icons.AutoMirrored.Filled.StickyNote2, "Notes", "Import and export", onNotesSettings)
                )
                if (settings.isEnabled(FeatureKey.BOOKMARKS)) add(
                    MenuEntry(Icons.Default.Bookmarks, "Bookmarks", "Import and export", onBookmarksSettings)
                )
                if (settings.isEnabled(FeatureKey.TASKS)) add(
                    MenuEntry(Icons.Default.Checklist, "Tasks", "Import and export", onTasksSettings)
                )
            }
            if (sections.isNotEmpty()) {
                MenuGroupLabel("Sections")
                MenuGroup {
                    sections.forEachIndexed { index, entry ->
                        if (index > 0) MenuDivider()
                        MenuRow(
                            icon = entry.icon,
                            title = entry.title,
                            description = entry.description,
                            onClick = entry.onClick,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

private data class MenuEntry(
    val icon: ImageVector,
    val title: String,
    val description: String,
    val onClick: () -> Unit,
)
