package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.AccentSoft
import com.sealbook.app.ui.theme.Control
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Panel
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted

/** The six things the vault holds, and the six screens that show them. */
enum class SealbookTab(val label: String, val icon: ImageVector, val feature: FeatureKey) {
    CONTACTS("Contacts", Icons.Default.Contacts, FeatureKey.CONTACTS),
    CALENDAR("Calendar", Icons.Default.CalendarMonth, FeatureKey.CALENDAR),
    NOTES("Notes", Icons.AutoMirrored.Filled.StickyNote2, FeatureKey.NOTES),
    BOOKMARKS("Bookmarks", Icons.Default.Bookmarks, FeatureKey.BOOKMARKS),
    TASKS("Tasks", Icons.Default.Checklist, FeatureKey.TASKS),
    DRIVE("Drive", Icons.Default.Folder, FeatureKey.DRIVE);

    companion object {
        fun of(feature: FeatureKey): SealbookTab = entries.first { it.feature == feature }
    }
}

/**
 * Home, the pinned sections and More. [current] is null on Home. A section that is
 * open but not pinned lights More, which is where it was reached from.
 */
@Composable
fun SealbookBottomBar(
    pinned: List<SealbookTab>,
    current: SealbookTab?,
    moreOpen: Boolean,
    onHome: () -> Unit,
    onTab: (SealbookTab) -> Unit,
    onMore: () -> Unit,
) {
    val moreActive = moreOpen || (current != null && current !in pinned)
    CappedFontScale {
        Column(modifier = Modifier.fillMaxWidth().background(Panel)) {
            HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.dividerSoft)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(top = 6.dp, bottom = Space.Xs, start = Space.Sm, end = Space.Sm),
            ) {
                BarItem("Home", Icons.Default.Home, active = current == null && !moreOpen, onClick = onHome)
                pinned.forEach { tab ->
                    BarItem(tab.label, tab.icon, active = tab == current && !moreOpen) { onTab(tab) }
                }
                BarItem("More", Icons.Default.GridView, active = moreActive, onClick = onMore)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarItem(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (active) Accent else TextMuted
    Column(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = Control.TouchTarget)
            .selectable(selected = active, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .size(width = 52.dp, height = 30.dp)
                .clip(Radius.Md)
                .background(if (active) AccentSoft else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(IconSize.Md))
        }
        Text(
            text = label,
            color = tint,
            fontSize = FontSize.Label,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
        )
    }
}
