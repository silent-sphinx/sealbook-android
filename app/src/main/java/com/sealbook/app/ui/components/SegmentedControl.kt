package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(Radius.Md)
            .background(colors.surface)
            .border(1.dp, colors.dividerStrong, Radius.Md)
            .padding(3.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(Radius.Sm)
                    .background(if (active) colors.accentSoft else Color.Transparent)
                    .selectable(selected = active, role = Role.RadioButton) { if (!active) onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(option),
                    color = if (active) colors.accent else colors.text,
                    fontSize = FontSize.Caption,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}
