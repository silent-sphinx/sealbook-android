package com.sealbook.app.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.storage.CalendarPrefsStore
import com.sealbook.app.data.storage.WeekStart
import com.sealbook.app.reminders.ReminderScheduler
import com.sealbook.app.ui.components.SegmentedControl
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Surface
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The calendar choices kept on this device: where a week starts, and whether events notify. */
@Composable
internal fun CalendarDisplaySection(session: Session) {
    val context = LocalContext.current
    val weekStart by CalendarPrefsStore.weekStart.collectAsState()
    val reminders by CalendarPrefsStore.eventReminders.collectAsState()
    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val scope = rememberCoroutineScope()
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    VaultSettingsCard(
        title = "First day of the week",
        subtitle = "The day the month, week and year views open each week on. Kept on this device.",
    ) {
        SegmentedControl(
            options = WeekStart.entries,
            selected = weekStart,
            label = { it.label },
            onSelect = CalendarPrefsStore::saveWeekStart,
        )
    }

    VaultSettingsCard(
        title = "Reminders",
        subtitle = "Reminders set on calendar events. Kept on this device. On the lock screen a " +
            "reminder says nothing of what it is for.",
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = reminders,
                    role = Role.Switch,
                    onValueChange = { on ->
                        CalendarPrefsStore.saveEventReminders(on)
                        // Applies now, and not at the next change to the vault.
                        scope.launch(Dispatchers.IO) {
                            ReminderScheduler.refresh(VaultStore.of(session).state.value.objects)
                        }
                        if (on && !allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Reminder notifications",
                color = TextPrimary,
                fontSize = FontSize.Body,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = reminders,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Background,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = TextMuted,
                    uncheckedTrackColor = Surface,
                ),
            )
        }
        if (reminders && !allowed) {
            Text(
                "Notifications are off for Sealbook, so these reminders will not show on this phone.",
                color = TextMuted,
                fontSize = FontSize.Caption,
            )
        }
    }
}
