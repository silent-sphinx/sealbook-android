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
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Control
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Line
import com.sealbook.app.ui.theme.Panel
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.Surface
import com.sealbook.app.ui.theme.TextMuted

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
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(Control.Regular)
            .clip(Radius.Md)
            .background(Panel)
            .border(1.dp, Line, Radius.Md)
            .padding(2.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(Radius.Md)
                    .background(if (active) Surface else Color.Transparent)
                    .selectable(selected = active, role = Role.RadioButton) { if (!active) onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(option),
                    color = if (active) Accent else TextMuted,
                    fontSize = FontSize.Caption,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}
