package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.Line
import com.sealbook.app.ui.theme.TextMuted

/** The two things the vault holds, and the two screens that show them. */
enum class SealbookTab(val label: String, val icon: ImageVector) {
    CONTACTS("Contacts", Icons.Default.Contacts),
    CALENDAR("Calendar", Icons.Default.CalendarMonth),
}

/**
 * Switches between the contacts and calendar screens.
 *
 * Deliberately plainer than Material's `NavigationBar`, whose indicator pill
 * and tonal surface sit at odds with the flat dark chrome the rest of the app
 * shares with the web client.
 */
@Composable
fun SealbookTabBar(current: SealbookTab, onSelect: (SealbookTab) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().background(Background)) {
        HorizontalDivider(thickness = 1.dp, color = Line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(vertical = 4.dp),
        ) {
            SealbookTab.entries.forEach { tab ->
                val active = tab == current
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = !active) { onSelect(tab) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (active) Accent else TextMuted,
                        modifier = Modifier.size(21.dp),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = if (active) Accent else TextMuted,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
