package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.*

@Composable
fun SettingsMenuScreen(
    onBack: () -> Unit,
    onAccountSettings: () -> Unit,
    onContactsSettings: () -> Unit,
    onCalendarSettings: () -> Unit
) {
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
                icon = Icons.Default.Contacts,
                title = "Contacts Settings",
                description = "Import, export, organize, and sync your contacts.",
                onClick = onContactsSettings
            )
            SettingsMenuButton(
                icon = Icons.Default.CalendarMonth,
                title = "Calendar Settings",
                description = "Import and export calendars and events.",
                onClick = onCalendarSettings
            )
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
