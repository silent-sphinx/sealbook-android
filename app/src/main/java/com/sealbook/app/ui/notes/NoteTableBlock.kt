package com.sealbook.app.ui.notes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.theme.NoteTextStyle
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.FontSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.size
import com.sealbook.app.ui.theme.Elevated
import com.sealbook.app.ui.theme.TextPrimary
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.NoteEditSession
import com.sealbook.app.data.note.NoteFind
import com.sealbook.app.data.note.NoteTables
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.TextMuted

/** Desktop's cell fills: translucent, so the text stays readable on a dark or light page. */
internal fun tableFill(name: String?): Color? = when (name) {
    "grey" -> Color(0x388F8F8F)
    "red" -> Color(0x38D27A7A)
    "amber" -> Color(0x38E0AF68)
    "green" -> Color(0x388FBF73)
    "blue" -> Color(0x387AA2F7)
    "purple" -> Color(0x38BB9AF7)
    else -> null
}

/**
 * A pipe table, drawn and edited as the web's is: bordered cells in a rounded
 * frame, a filled header, and the cell fills and row heights its layout comment
 * names. A cell edit rewrites only its own row of [source].
 *
 * A cell merged downwards (`rs=` in the layout comment) is drawn as one tall
 * cell and the cells it covers are not shown.
 */
@Composable
internal fun NoteTableBlock(
    source: String,
    palette: MarkdownPalette,
    onChange: (String) -> Unit,
    onDelete: () -> Unit,
    focusFirstCell: Boolean,
    onFocusedFirstCell: () -> Unit,
    readOnly: Boolean = false,
    found: (NoteFind.Cell) -> FoundHere = { FoundHere() },
    onOpenLink: (String) -> Unit = {},
) {
    val model = remember(source) { NoteTables.read(source) } ?: return
    val latest by rememberUpdatedState(source)
    var hasFocus by remember { mutableStateOf(false) }
    var activeRow by remember { mutableStateOf(0) }
    var activeColumn by remember { mutableStateOf(0) }
    val firstCell = remember { FocusRequester() }
    LaunchedEffect(focusFirstCell) {
        if (focusFirstCell) {
            firstCell.requestFocus()
            onFocusedFirstCell()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { hasFocus = it.hasFocus },
    ) {
        if (hasFocus && !readOnly) {
            TableTools(
                canInsertAbove = activeRow >= 1,
                canRemoveRow = activeRow >= 1 && model.rows.size > 1,
                canRemoveColumn = model.columns > 1,
                onRowAbove = {
                    onChange(NoteTables.addRow(latest, activeRow))
                    activeRow += 1
                },
                onRowBelow = { onChange(NoteTables.addRow(latest, activeRow + 1)) },
                onColumnLeft = {
                    onChange(NoteTables.addColumn(latest, activeColumn))
                    activeColumn += 1
                },
                onColumnRight = { onChange(NoteTables.addColumn(latest, activeColumn + 1)) },
                onRemoveRow = { onChange(NoteTables.removeRow(latest, activeRow)) },
                onRemoveColumn = { onChange(NoteTables.removeColumn(latest, activeColumn)) },
                fill = model.layout.fills["$activeRow.$activeColumn"],
                height = model.layout.heights[activeRow],
                onFill = { onChange(NoteTables.setFill(latest, activeRow, activeColumn, it)) },
                onHeight = { onChange(NoteTables.setHeight(latest, activeRow, it)) },
                onDelete = onDelete,
            )
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val widths = NoteTables.fitColumns(model.layout.widths, model.columns, maxWidth.value)
            val frame = Radius.Md
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(frame)
                    .border(1.dp, palette.line, frame)
                    .horizontalScroll(rememberScrollState()),
            ) {
                val rows = listOf(model.header) + model.rows
                val covered = coveredCells(model, rows.size)
                TableGrid(
                    widths = widths,
                    rowCount = rows.size,
                    minHeights = model.layout.heights,
                ) {
                    rows.forEachIndexed { rowIndex, cells ->
                        var at = 0
                        cells.forEachIndexed { index, cell ->
                            val position = at
                            at += cell.span
                            if ("$rowIndex.$position" in covered) return@forEachIndexed
                            val rowSpan = (model.layout.rowspans["$rowIndex.$position"] ?: 1)
                                .coerceAtMost(rows.size - rowIndex)
                            val fill = tableFill(model.layout.fills["$rowIndex.$position"])
                                ?: if (rowIndex == 0) palette.surface else Color.Transparent
                            val actions = if (readOnly) emptyList() else buildList {
                                if (NoteTables.canMergeRight(source, rowIndex, index)) {
                                    add(MenuChoice("Merge right", false, null) { onChange(NoteTables.mergeRight(latest, rowIndex, index)) })
                                }
                                if (NoteTables.canMergeDown(source, rowIndex, index)) {
                                    add(MenuChoice("Merge down", false, null) { onChange(NoteTables.mergeDown(latest, rowIndex, index)) })
                                }
                                if (NoteTables.isMerged(source, rowIndex, index)) {
                                    add(MenuChoice("Unmerge", false, null) { onChange(NoteTables.unmerge(latest, rowIndex, index)) })
                                }
                            }
                            TableCellField(
                                actions = actions,
                                raw = cell.raw,
                                readOnly = readOnly,
                                header = rowIndex == 0,
                                align = model.align.getOrNull(position),
                                fill = fill,
                                palette = palette,
                                drawRight = at < model.columns,
                                drawBottom = rowIndex + rowSpan < rows.size,
                                focus = firstCell.takeIf { rowIndex == 0 && index == 0 },
                                onFocus = { activeRow = rowIndex; activeColumn = position },
                                onChange = { onChange(NoteTables.setCell(latest, rowIndex, index, it)) },
                                found = found(NoteFind.Cell(rowIndex, index)),
                                onOpenLink = onOpenLink,
                                modifier = Modifier.then(GridCell(rowIndex, position, cell.span, rowSpan)),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Grid positions ("row.column") that a merged cell above covers. */
private fun coveredCells(model: NoteTables.Model, rowCount: Int): Set<String> {
    val covered = mutableSetOf<String>()
    model.layout.rowspans.forEach { (key, span) ->
        val row = key.substringBefore('.').toIntOrNull() ?: return@forEach
        val column = key.substringAfter('.')
        for (r in row + 1 until minOf(row + span, rowCount)) covered += "$r.$column"
    }
    return covered
}

private class GridCell(val row: Int, val position: Int, val columns: Int, val rows: Int) : Modifier.Element,
    androidx.compose.ui.layout.ParentDataModifier {
    override fun androidx.compose.ui.unit.Density.modifyParentData(parentData: Any?): Any = this@GridCell
}

/**
 * Lays cells on a grid where a cell may span several columns and rows. A row is
 * as tall as its tallest single-row cell (or its layout height); a merged cell
 * that needs more grows its last row.
 */
@Composable
private fun TableGrid(
    widths: List<Float>,
    rowCount: Int,
    minHeights: Map<Int, Int>,
    content: @Composable () -> Unit,
) {
    val total = widths.sum().dp
    androidx.compose.ui.layout.Layout(content = content, modifier = Modifier.width(total)) { measurables, _ ->
        // Each edge is rounded from the running total, so rounding cannot add up across columns.
        val edges = widths.runningFold(0f) { at, width -> at + width }.map { it.dp.roundToPx() }
        fun left(cell: GridCell) = edges[minOf(widths.size, cell.position)]
        fun widthOf(cell: GridCell) = edges[minOf(widths.size, cell.position + cell.columns)] - left(cell)
        val cells = measurables.map { it to (it.parentData as GridCell) }
        val heights = IntArray(rowCount) { (minHeights[it] ?: 0).dp.roundToPx() }
        val natural = cells.map { (m, d) -> m.maxIntrinsicHeight(widthOf(d)) }
        cells.forEachIndexed { i, (_, d) ->
            if (d.rows == 1) heights[d.row] = maxOf(heights[d.row], natural[i])
        }
        cells.forEachIndexed { i, (_, d) ->
            if (d.rows > 1) {
                val last = minOf(rowCount, d.row + d.rows) - 1
                val have = (d.row..last).sumOf { heights[it] }
                if (have < natural[i]) heights[last] += natural[i] - have
            }
        }
        val tops = IntArray(rowCount + 1)
        for (r in 0 until rowCount) tops[r + 1] = tops[r] + heights[r]
        val placed = cells.map { (m, d) ->
            val end = minOf(rowCount, d.row + d.rows)
            val width = widthOf(d)
            m.measure(androidx.compose.ui.unit.Constraints.fixed(width, tops[end] - tops[d.row])) to d
        }
        layout(edges.last(), tops[rowCount]) {
            placed.forEach { (p, d) -> p.place(left(d), tops[d.row]) }
        }
    }
}

@Composable
private fun TableCellField(
    actions: List<MenuChoice>,
    raw: String,
    readOnly: Boolean,
    header: Boolean,
    align: Markdown.Align?,
    fill: Color,
    palette: MarkdownPalette,
    drawRight: Boolean,
    drawBottom: Boolean,
    focus: FocusRequester?,
    onFocus: () -> Unit,
    onChange: (String) -> Unit,
    found: FoundHere,
    onOpenLink: (String) -> Unit,
    modifier: Modifier,
) {
    val focusManager = LocalFocusManager.current
    var value by remember { mutableStateOf(TextFieldValue(raw)) }
    var focused by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    // The source holds the cell trimmed, so a trailing space just typed is not a change to undo.
    LaunchedEffect(raw) {
        if (raw != value.text.trim()) {
            value = TextFieldValue(raw, TextRange(NoteEditSession.carryOffset(value.text, raw, value.selection.end)))
        }
    }

    val cache = remember { MarkdownSpanCache() }
    val transformation = remember(palette, focused, found) {
        MarkdownVisualTransformation(palette, cache, if (focused) 0..Int.MAX_VALUE else null, found = found)
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val matchVisibility = remember { BringIntoViewRequester() }
    RevealMatch(found, focused, { layout }, matchVisibility)
    val currentOpen by rememberUpdatedState(onOpenLink)

    Box(
        modifier = modifier
            .pointerInput(actions.isNotEmpty()) {
                if (actions.isEmpty()) return@pointerInput
                // Watched ahead of the field and never consumed, so taps and typing reach it as usual.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var still = true
                        while (still) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes
                                .firstOrNull { it.id == down.id }
                            still = change != null && change.pressed &&
                                (change.position - down.position).getDistance() <= viewConfiguration.touchSlop
                        }
                        false
                    }
                    if (held == null) menuOpen = true
                }
            }
            .background(fill)
            .drawBehind {
                val stroke = 1.dp.toPx()
                if (drawRight) drawLine(palette.line, Offset(size.width - stroke / 2, 0f), Offset(size.width - stroke / 2, size.height), stroke)
                if (drawBottom) drawLine(palette.line, Offset(0f, size.height - stroke / 2), Offset(size.width, size.height - stroke / 2), stroke)
            }
            .then(if (focused) Modifier.border(BorderStroke(2.dp, palette.accentDim)) else Modifier),
    ) {
        BasicTextField(
            value = value,
            readOnly = readOnly,
            onValueChange = { next ->
                val clean = next.text.replace("\n", "").replace("\r", "")
                value = TextFieldValue(
                    clean,
                    TextRange(next.selection.start.coerceAtMost(clean.length), next.selection.end.coerceAtMost(clean.length)),
                )
                if (clean.trim() != raw) onChange(clean)
            },
            textStyle = NoteTextStyle.copy(
                color = palette.text,
                fontSize = if (header) 13.sp else 15.sp,
                lineHeight = if (header) 20.sp else 24.sp,
                fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = when (align) {
                    Markdown.Align.CENTER -> TextAlign.Center
                    Markdown.Align.RIGHT -> TextAlign.End
                    else -> TextAlign.Start
                },
            ),
            cursorBrush = SolidColor(palette.accent),
            visualTransformation = transformation,
            onTextLayout = { layout = it },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Next) }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .bringIntoViewRequester(matchVisibility)
                .opensLinks({ layout }, editable = { focused && !readOnly }, onOpen = { currentOpen(it) })
                .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocus()
                },
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Elevated) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label, color = TextPrimary, fontSize = FontSize.Body) },
                    onClick = {
                        menuOpen = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

@Composable
private fun TableTools(
    canInsertAbove: Boolean,
    canRemoveRow: Boolean,
    canRemoveColumn: Boolean,
    onRowAbove: () -> Unit,
    onRowBelow: () -> Unit,
    onColumnLeft: () -> Unit,
    onColumnRight: () -> Unit,
    onRemoveRow: () -> Unit,
    onRemoveColumn: () -> Unit,
    fill: String?,
    height: Int?,
    onFill: (String?) -> Unit,
    onHeight: (Int?) -> Unit,
    onDelete: () -> Unit,
) {
    val shape = Radius.Md
    Row(
        modifier = Modifier
            .padding(bottom = 6.dp)
            .clip(shape)
            .background(SealbookTheme.colors.elevated)
            .border(1.dp, SealbookTheme.colors.dividerStrong, shape)
            .horizontalScroll(rememberScrollState())
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolText("Row above", enabled = canInsertAbove, onClick = onRowAbove)
        ToolText("Row below", onClick = onRowBelow)
        ToolText("Column left", onClick = onColumnLeft)
        ToolText("Column right", onClick = onColumnRight)
        ToolText("Remove row", enabled = canRemoveRow, onClick = onRemoveRow)
        ToolText("Remove column", enabled = canRemoveColumn, onClick = onRemoveColumn)
        TableMenu("Fill", FILL_NAMES.map { name ->
            MenuChoice(name?.replaceFirstChar { it.uppercase() } ?: "None", name == fill, tableFill(name)) { onFill(name) }
        })
        TableMenu("Height", HEIGHTS.map { (label, value) ->
            MenuChoice(label, value == height, null) { onHeight(value) }
        })
        ToolText("Delete table", danger = true, onClick = onDelete)
    }
}

private val FILL_NAMES = listOf(null, "grey", "red", "amber", "green", "blue", "purple")

/** The web's row-height presets. */
private val HEIGHTS = listOf("Auto" to null, "Short" to 32, "Medium" to 48, "Tall" to 72, "Extra tall" to 104)

private class MenuChoice(val label: String, val selected: Boolean, val swatch: Color?, val onClick: () -> Unit)

@Composable
private fun TableMenu(label: String, choices: List<MenuChoice>) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolText(label, onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Elevated) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(choice.swatch ?: Color.Transparent)
                                    .border(1.dp, SealbookTheme.colors.dividerStrong, RoundedCornerShape(3.dp)),
                            )
                            Text(
                                choice.label,
                                color = if (choice.selected) TextPrimary else TextMuted,
                                fontSize = FontSize.Body,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                        }
                    },
                    onClick = {
                        open = false
                        choice.onClick()
                    },
                )
            }
        }
    }
}

@Composable
private fun ToolText(label: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (!enabled) TextMuted.copy(alpha = 0.4f) else if (danger) Danger else TextMuted,
        fontSize = FontSize.Caption,
        modifier = Modifier
            .clip(Radius.Sm)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
    )
}
