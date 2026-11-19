package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.Line
import com.sealbook.app.ui.theme.TextMuted

/** The five things the vault holds, and the five screens that show them. */
enum class SealbookTab(val label: String, val icon: ImageVector, val feature: FeatureKey) {
    CONTACTS("Contacts", Icons.Default.Contacts, FeatureKey.CONTACTS),
    CALENDAR("Calendar", Icons.Default.CalendarMonth, FeatureKey.CALENDAR),
    NOTES("Notes", Icons.AutoMirrored.Filled.StickyNote2, FeatureKey.NOTES),
    BOOKMARKS("Bookmarks", Icons.Default.Bookmarks, FeatureKey.BOOKMARKS),
    TASKS("Tasks", Icons.Default.Checklist, FeatureKey.TASKS),
}

/**
 * Switches between the screens the account has turned on.
 *
 * Deliberately plainer than Material's `NavigationBar`, whose indicator pill
 * and tonal surface sit at odds with the flat dark chrome the rest of the app
 * shares with the web client.
 *
 * A feature switched off in the account settings loses its tab, and a single
 * remaining feature loses the bar: one tab that cannot be left is a strip of
 * chrome doing nothing. The tab for the screen in view is kept whatever the
 * settings say, so turning a feature off while standing on it does not leave
 * the bar without a current tab.
 */
@Composable
fun SealbookTabBar(current: SealbookTab, onSelect: (SealbookTab) -> Unit) {
    val settings by AccountSettingsStore.settings.collectAsState()
    val tabs = SealbookTab.entries.filter { it == current || settings.isEnabled(it.feature) }
    if (tabs.size < 2) return

    Column(modifier = Modifier.fillMaxWidth().background(Background)) {
        HorizontalDivider(thickness = 1.dp, color = Line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(vertical = 4.dp),
        ) {
            tabs.forEach { tab ->
                val active = tab == current
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .selectable(selected = active, role = Role.Tab) { if (!active) onSelect(tab) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = null,
                        tint = if (active) Accent else TextMuted,
                        modifier = Modifier.size(21.dp),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = if (active) Accent else TextMuted,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
