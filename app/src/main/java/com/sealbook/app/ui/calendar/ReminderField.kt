package com.sealbook.app.ui.calendar

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import com.sealbook.app.data.calendar.Reminders
import com.sealbook.app.data.model.EventAlert
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.Surface
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

/** The event's reminders as removable chips, and a dropdown of presets to add. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReminderField(
    alerts: List<EventAlert>,
    allDay: Boolean,
    onChange: (List<EventAlert>) -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var notificationsAllowed by remember { mutableStateOf(notificationsGranted(context)) }
    val askNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> notificationsAllowed = granted }
    val offered = Reminders.presets(allDay).filter { minutes -> alerts.none { it.minutesBefore == minutes } }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (alerts.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                alerts.forEach { alert ->
                    val label = Reminders.label(alert.minutesBefore, allDay)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Surface)
                            .padding(start = 8.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, color = TextPrimary, fontSize = 12.sp)
                        IconButton(onClick = { onChange(alerts - alert) }, modifier = Modifier.size(22.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Remove reminder $label",
                                tint = TextMuted,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
        }
        if (alerts.size < Reminders.MAX_EVENT_ALERTS && offered.isNotEmpty()) {
            ExposedDropdownMenuBox(expanded = menu, onExpandedChange = { menu = it }) {
                OutlinedTextField(
                    value = if (alerts.isEmpty()) "No reminders" else "Add another",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Reminders", fontSize = 11.sp) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = menu) },
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                    shape = RoundedCornerShape(10.dp),
                    colors = formTextFieldColors(),
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    offered.forEach { minutes ->
                        DropdownMenuItem(
                            text = { Text(Reminders.label(minutes, allDay), fontSize = 13.sp) },
                            onClick = {
                                menu = false
                                onChange(Reminders.withAdded(alerts, minutes))
                                if (!notificationsAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                        )
                    }
                }
            }
        }
        if (alerts.isNotEmpty() && !notificationsAllowed) {
            Text(
                text = "Notifications are off for Sealbook, so these reminders will not show on this phone.",
                color = TextMuted,
                fontSize = 11.sp,
            )
        }
    }
}

private fun notificationsGranted(context: android.content.Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled()
