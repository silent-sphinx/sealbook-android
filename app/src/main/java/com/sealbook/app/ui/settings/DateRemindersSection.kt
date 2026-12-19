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
import com.sealbook.app.data.storage.DateReminderSettings
import com.sealbook.app.data.storage.DateReminderStore
import com.sealbook.app.reminders.ReminderScheduler
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Surface
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Whether birthdays and other dates on contacts raise reminders, kept on this device. */
@Composable
internal fun DateRemindersSection(session: Session) {
    val context = LocalContext.current
    val store = remember { DateReminderStore(context) }
    var settings by remember { mutableStateOf(store.load()) }
    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val scope = rememberCoroutineScope()
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun change(next: DateReminderSettings) {
        settings = next
        store.save(next)
        // The schedule is rebuilt from the vault, so the new choice applies now
        // and not at the next change to it.
        scope.launch(Dispatchers.IO) {
            ReminderScheduler.refresh(VaultStore.of(session).state.value.objects)
        }
    }

    VaultSettingsCard(
        title = "Date reminders",
        subtitle = "Birthdays, anniversaries and other dates on contacts. Kept on this device. " +
            "On the lock screen a reminder says nothing of who it is for.",
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = settings.enabled,
                    role = Role.Switch,
                    onValueChange = { on ->
                        change(settings.copy(enabled = on))
                        if (on && !allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Remind me of dates", color = TextPrimary, fontSize = FontSize.Body, modifier = Modifier.weight(1f))
            Switch(
                checked = settings.enabled,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Background,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = TextMuted,
                    uncheckedTrackColor = Surface,
                ),
            )
        }
        if (settings.enabled) {
            SettingsDropdown(
                label = "How early",
                options = DateReminderStore.LEADS.map { DropdownOption(it, DateReminderStore.leadLabel(it)) },
                selected = settings.leadDays,
                onSelect = { change(settings.copy(leadDays = it)) },
            )
            SettingsDropdown(
                label = "Time of day",
                options = DateReminderStore.TIMES.map { DropdownOption(it, DateReminderStore.timeLabel(it)) },
                selected = settings.minutes,
                onSelect = { change(settings.copy(minutes = it)) },
            )
            if (!allowed) {
                Text(
                    "Notifications are off for Sealbook, so these reminders will not show on this phone.",
                    color = TextMuted,
                    fontSize = FontSize.Caption,
                )
            }
        }
    }
}
