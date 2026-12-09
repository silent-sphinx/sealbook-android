package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme

/**
 * A row of mutually exclusive choices sharing one container, with the
 * selection drawn inside it.
 *
 * One container rather than separate slabs, so the options read as a group and
 * the chosen one reads as chosen. Exposed to accessibility as a radio group.
 * Past [MAX_SHARED] options the segments take their own width and the row
 * scrolls, since a phone cannot fit more evenly shared labels.
 */
@Composable
fun <T> SegmentedControl(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SealbookTheme.colors
    val well = if (colors.isDark) Color.Black.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.04f)
    val chosen = if (colors.isDark) Color.White.copy(alpha = 0.08f) else colors.elevated
    val shared = options.size <= MAX_SHARED
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(Radius.Md)
            .background(well)
            .border(1.dp, colors.divider, Radius.Md)
            .then(if (shared) Modifier else Modifier.horizontalScroll(rememberScrollState()))
            .padding(3.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val active = option == selected
            // A scrolling row keeps the chosen segment in sight, including the one it opens on.
            val reveal = remember { BringIntoViewRequester() }
            if (!shared && active) LaunchedEffect(option) { reveal.bringIntoView() }
            Box(
                modifier = Modifier
                    .then(if (shared) Modifier.weight(1f) else Modifier.widthIn(min = 64.dp).bringIntoViewRequester(reveal))
                    .fillMaxHeight()
                    .clip(Radius.Sm)
                    .background(if (active) chosen else Color.Transparent)
                    .selectable(selected = active, role = Role.RadioButton) { if (!active) onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    modifier = if (shared) Modifier else Modifier.padding(horizontal = 12.dp),
                    text = label(option),
                    color = if (active) colors.text else colors.mute,
                    fontSize = FontSize.Caption,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

private const val MAX_SHARED = 4
