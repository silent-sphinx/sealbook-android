package com.sealbook.app.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.NoteTables
import com.sealbook.app.data.note.NoteTables.Action
import com.sealbook.app.ui.components.CappedFontScale
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.ui.theme.toneOnSurface

/** Desktop's row heights: what the button says, what TalkBack says, and the height in dp. */
private val HEIGHTS = listOf(
    Triple("Auto", "Automatic", null),
    Triple("S", "Short", 32),
    Triple("M", "Medium", 48),
    Triple("L", "Tall", 72),
    Triple("XL", "Extra tall", 104),
)

private val ALIGNS = listOf(
    Triple(Markdown.Align.LEFT, "Align left", Icons.AutoMirrored.Filled.FormatAlignLeft),
    Triple(Markdown.Align.CENTER, "Align centre", Icons.Default.FormatAlignCenter),
    Triple(Markdown.Align.RIGHT, "Align right", Icons.AutoMirrored.Filled.FormatAlignRight),
)

/** Desktop's cell colours, by the names the layout comment keeps them under. */
private val FILLS = mapOf(
    "grey" to Color(0xFF8F8F8F),
    "red" to Color(0xFFD27A7A),
    "amber" to Color(0xFFE0AF68),
    "green" to Color(0xFF8FBF73),
    "blue" to Color(0xFF7AA2F7),
    "purple" to Color(0xFFBB9AF7),
)

/** A cell's fill: translucent, so the text stays readable on a dark or light page. */
internal fun tableFill(name: String?): Color? = FILLS[name]?.copy(alpha = 0.22f)

/** What the bar holds while the cursor is in the cell [state] is about. */
@Composable
internal fun TableTools(
    state: NoteTables.State,
    menus: BarMenus,
    onAction: (Action) -> Unit,
    onDelete: () -> Unit,
) {
    fun pick(action: Action) {
        menus.close()
        onAction(action)
    }

    TableMenu("Row", BarMenu.ROW, 264.dp, menus) {
        MenuAction("Insert row above", Icons.Default.ArrowUpward, enabled = Action.InsertRowAbove !in state.refused) { pick(Action.InsertRowAbove) }
        MenuAction("Insert row below", Icons.Default.ArrowDownward) { pick(Action.InsertRowBelow) }
        MenuDivider()
        MenuCaption("Height")
        CappedFontScale {
            Row(modifier = Modifier.padding(horizontal = Space.Md)) {
                for ((label, name, height) in HEIGHTS) {
                    Choice(name, lit = state.heights.all { it == height }, onClick = { pick(Action.SetHeight(height)) }) { ink ->
                        Text(label, color = ink, fontSize = FontSize.Small, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        MenuDivider()
        MenuAction("Delete row", Icons.Default.Delete, enabled = Action.DeleteRow !in state.refused, danger = true) { pick(Action.DeleteRow) }
    }
    TableMenu("Column", BarMenu.COLUMN, 264.dp, menus) {
        MenuAction("Insert column left", Icons.AutoMirrored.Filled.ArrowBack) { pick(Action.InsertColumnLeft) }
        MenuAction("Insert column right", Icons.AutoMirrored.Filled.ArrowForward) { pick(Action.InsertColumnRight) }
        MenuDivider()
        MenuCaption("Align")
        Row(modifier = Modifier.padding(horizontal = Space.Md)) {
            for ((align, name, icon) in ALIGNS) {
                val lit = state.aligns.all { it == align }
                Choice(name, lit, onClick = { pick(Action.SetAlign(align.takeUnless { lit })) }) { ink ->
                    Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(IconSize.Md))
                }
            }
        }
        MenuDivider()
        MenuAction("Delete column", Icons.Default.Delete, enabled = Action.DeleteColumn !in state.refused, danger = true) { pick(Action.DeleteColumn) }
    }
    TableMenu("Cell", BarMenu.CELL, 296.dp, menus) {
        MenuCaption("Colour")
        Row(modifier = Modifier.padding(horizontal = Space.Sm)) {
            for (name in listOf(null) + FILLS.keys) Swatch(name, current = name == state.fill) { pick(Action.SetFill(name)) }
        }
        MenuDivider()
        MenuAction("Merge right", Icons.AutoMirrored.Filled.ArrowForward, enabled = Action.MergeRight !in state.refused) { pick(Action.MergeRight) }
        MenuAction("Merge down", Icons.Default.ArrowDownward, enabled = Action.MergeDown !in state.refused) { pick(Action.MergeDown) }
        MenuAction("Split cell", Icons.Default.Splitscreen, enabled = Action.Split !in state.refused) { pick(Action.Split) }
    }
    MenuAnchor(
        own = BarMenu.TABLE,
        menus = menus,
        width = 200.dp,
        button = { toggle -> ToolButton(Icons.Default.MoreVert, "Table options", lit = menus.open == BarMenu.TABLE, role = Role.DropdownList, onClick = toggle) },
    ) {
        MenuAction("Delete table", Icons.Default.Delete, danger = true) {
            menus.close()
            onDelete()
        }
    }
}

@Composable
private fun TableMenu(
    label: String,
    own: BarMenu,
    width: Dp,
    menus: BarMenus,
    content: @Composable ColumnScope.() -> Unit,
) {
    val open = menus.open == own
    MenuAnchor(
        own = own,
        menus = menus,
        width = width,
        button = { toggle ->
            BarButton(
                onClick = toggle,
                fill = litFill(open, off = SealbookTheme.colors.hover),
                role = Role.DropdownList,
                margin = PaddingValues(horizontal = 3.dp),
                padding = PaddingValues(start = 12.dp, end = 8.dp),
            ) {
                Text(label, color = if (open) Accent else TextPrimary, fontSize = FontSize.Small, fontWeight = FontWeight.Medium)
                Icon(
                    Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = if (open) Accent else TextMuted,
                    modifier = Modifier.padding(start = 2.dp).size(IconSize.Sm),
                )
            }
        },
        content = content,
    )
}

/** One of a few short choices side by side. */
@Composable
private fun Choice(name: String, lit: Boolean, onClick: () -> Unit, content: @Composable (ink: Color) -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .selectable(selected = lit, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name }
            .padding(vertical = 6.dp)
            .clip(Radius.Md)
            .background(litFill(lit)),
        contentAlignment = Alignment.Center,
    ) {
        content(if (lit) Accent else TextMuted)
    }
}

@Composable
private fun Swatch(name: String?, current: Boolean, onClick: () -> Unit) {
    val colors = SealbookTheme.colors
    val edge = FILLS[name]?.let { toneOnSurface(it, colors.isDark) } ?: colors.dividerStrong
    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 48.dp)
            .selectable(selected = current, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name?.replaceFirstChar { it.uppercase() } ?: "No colour" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(Radius.Full)
                .background(tableFill(name) ?: Color.Transparent)
                .border(1.5.dp, edge, Radius.Full),
            contentAlignment = Alignment.Center,
        ) {
            if (current) Icon(Icons.Default.Check, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(IconSize.Sm))
        }
    }
}
