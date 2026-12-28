package com.sealbook.app.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.MultiParagraphIntrinsics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.MarkdownHighlight
import com.sealbook.app.data.note.NoteFind
import com.sealbook.app.data.note.NoteTables
import com.sealbook.app.ui.components.outset
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.NoteTextStyle
import com.sealbook.app.ui.theme.SealbookTheme

/** The table cell the cursor is in, by the table's place among the note's segments, and what is typed there. */
internal data class CellCursor(val table: Int, val row: Int, val index: Int, val value: TextFieldValue) {
    constructor(table: Int, at: NoteTables.Placed, value: TextFieldValue) : this(table, at.row, at.index, value)

    fun isAt(cell: NoteTables.Placed) = row == cell.row && index == cell.index
}

/** The note page's side padding, which a table too wide for the page runs out through. */
internal val PAGE_SIDE = 24.dp

private val CELL_SIDE = 12.dp

/** Room past a cell's text, so that rounding or the cursor cannot push its last word to a new line. */
private val CELL_SLACK = 4.dp

private val CORNER = 8.dp

private val SHADOW = 10.dp

/**
 * A pipe table, drawn and edited as desktop's is: bordered cells in a rounded
 * frame, a filled header, and the cell fills and row heights its layout comment
 * names.
 *
 * It fills the page for as long as no word has to break. Past that its columns are
 * as wide as their text, and it runs to the edge of the screen and scrolls there
 * beside its first column, which stays in place.
 */
@Composable
internal fun NoteTableBlock(
    source: String,
    palette: MarkdownPalette,
    /** Null while the cursor is not in this table. */
    cursor: CellCursor?,
    onFocusCell: (NoteTables.Placed) -> Unit,
    onEditCell: (NoteTables.Placed, TextFieldValue) -> Unit,
    /** Whether an open menu acts on the cell, which tints it. */
    marked: (NoteTables.Placed) -> Boolean = { false },
    /** How much of the page an open menu covers, in pixels, which the cursor's cell is kept above. */
    covered: Int = 0,
    readOnly: Boolean = false,
    found: (NoteFind.Cell) -> FoundHere = { FoundHere() },
    onOpenLink: (String) -> Unit = {},
) {
    val model = remember(source) { NoteTables.read(source) } ?: return
    val cells = remember(model) { NoteTables.placed(model) }
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val sizes = remember(density, fonts, palette) { CellSizes(density, fonts, palette) }
    val needs = remember(cells, sizes) { sizes.columns(model.columns, cells) }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val page = maxWidth.value
        val words = needs.map { it.word }
        val wide = words.sum() > page
        val widths = if (wide) needs.map { it.text } else NoteTables.fitColumns(model.layout.widths, words, page)
        // Each edge is rounded from the running total, so rounding cannot add up across columns.
        val edges = with(density) { widths.runningFold(0f) { at, width -> at + width }.map { it.dp.roundToPx() } }
        // A cell merged across out of the first column has no edge to stay in place at.
        val pinned = wide && widths[0] <= page / 2 && cells.none { it.columns.first == 0 && it.columns.last > 0 }
        val side = if (wide) PAGE_SIDE else 0.dp
        val scroll = rememberScrollState()

        val seen = cells.firstOrNull { cursor?.isAt(it) == true }
            ?: cells.firstOrNull { found(NoteFind.Cell(it.row, it.index)).current != null }
        val jump = seen?.let { found(NoteFind.Cell(it.row, it.index)).jump }
        LaunchedEffect(seen?.row, seen?.columns, cursor?.value?.text, jump, edges) {
            if (!wide || seen == null || pinned && seen.columns.first == 0) return@LaunchedEffect
            // A column just added is only there to scroll to once it is laid out.
            withFrameNanos { }
            val target = NoteTables.scrollToSee(
                from = edges[seen.columns.first],
                to = edges[seen.columns.last + 1],
                scrolled = scroll.value,
                view = constraints.maxWidth,
                pinned = if (pinned) edges[1] else 0,
            )
            if (target != scroll.value) scroll.animateScrollTo(target)
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides StayPut) {
            Box(
                modifier = Modifier
                    .outset(end = side)
                    .clipToBounds()
                    .tableFrame(palette.line, edges.last(), scrolled = { scroll.value }, pinned)
                    .horizontalScroll(scroll, enabled = wide)
                    .padding(end = side),
            ) {
                TableGrid(edges, model.rows.size + 1, model.layout.heights, scrolled = { scroll.value }) {
                    cells.forEach { cell ->
                        key(cell.row, cell.index) {
                            val fill = tableFill(model.layout.fills["${cell.row}.${cell.columns.first}"])
                                ?: if (cell.row == 0) palette.surface else Color.Transparent
                            val stays = pinned && cell.columns.first == 0
                            TableCell(
                                cell = cell,
                                typed = cursor?.takeIf { it.isAt(cell) }?.value,
                                covered = covered,
                                readOnly = readOnly,
                                align = model.align.getOrNull(cell.columns.first),
                                palette = palette,
                                onFocus = { onFocusCell(cell) },
                                onEdit = { onEditCell(cell, it) },
                                found = found(NoteFind.Cell(cell.row, cell.index)),
                                onOpenLink = onOpenLink,
                                modifier = GridCell(cell, stays)
                                    .then(if (stays) Modifier.background(Background).castsShadow { scroll.value > 0 } else Modifier)
                                    .background(fill)
                                    .then(if (marked(cell)) Modifier.background(SealbookTheme.colors.accentSoft) else Modifier)
                                    .cellLines(
                                        palette.line,
                                        right = cell.columns.last < model.columns - 1,
                                        bottom = cell.rows.last < model.rows.size,
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Leaves a table where it is scrolled to when something in it asks to be seen, as
 * that would stop at the edge of the window, under the first column.
 */
private object StayPut : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

private fun cellStyle(header: Boolean) = NoteTextStyle.copy(
    fontSize = if (header) 13.sp else 15.sp,
    lineHeight = if (header) 20.sp else 24.sp,
    fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
)

/** A cell is one line of text, so a `-` or `>` that starts it is only that. */
private fun cellSpans() = MarkdownSpanCache { MarkdownHighlight.inline(it, 0) }

/** The widths, in dp, that text takes up as it is drawn: that of its longest [word], and of all of it on one line. */
private data class Need(val word: Float, val text: Float)

/** Measures a table's text, keeping what each cell came to so that typing in one measures only that one. */
private class CellSizes(private val density: Density, private val fonts: FontFamily.Resolver, private val palette: MarkdownPalette) {

    private var known = emptyMap<Pair<String, Boolean>, Need>()

    private fun measure(raw: String, header: Boolean): Need {
        val shown = MarkdownVisualTransformation(palette, cellSpans(), active = null).filter(AnnotatedString(raw)).text
        val width = MultiParagraphIntrinsics(shown, cellStyle(header), emptyList(), density, fonts)
        return with(density) { Need(width.minIntrinsicWidth.toDp().value, width.maxIntrinsicWidth.toDp().value) }
    }

    /** What each of [count] columns needs for the cells that are in it alone. */
    fun columns(count: Int, cells: List<NoteTables.Placed>): List<Need> {
        val own = cells.filter { it.columns.first == it.columns.last }.groupBy({ it.columns.first }, { it.raw to (it.row == 0) })
        known = own.values.flatten().distinct().associateWith { known[it] ?: measure(it.first, header = it.second) }
        val around = (CELL_SIDE * 2 + CELL_SLACK).value
        return List(count) { column ->
            val needs = own[column].orEmpty().map(known::getValue)
            Need(
                word = NoteTables.columnWidth(column, (needs.maxOfOrNull { it.word } ?: 0f) + around),
                text = NoteTables.columnWidth(column, (needs.maxOfOrNull { it.text } ?: 0f) + around),
            )
        }
    }
}

/** The outline, which ends where the table does and starts at its first column, however far it is scrolled. */
private fun Modifier.tableFrame(line: Color, width: Int, scrolled: () -> Int, pinned: Boolean) = drawWithContent {
    val stroke = 1.dp.toPx()
    val left = if (pinned) 0f else -scrolled().toFloat()
    val right = (width - scrolled()).toFloat()
    val outline = Path().apply { addRoundRect(RoundRect(left, 0f, right, size.height, CornerRadius(CORNER.toPx()))) }
    clipPath(outline) { this@drawWithContent.drawContent() }
    drawRoundRect(
        color = line,
        topLeft = Offset(left + stroke / 2, stroke / 2),
        size = Size(right - left - stroke, size.height - stroke),
        cornerRadius = CornerRadius(CORNER.toPx() - stroke / 2),
        style = Stroke(stroke),
    )
}

private fun Modifier.cellLines(line: Color, right: Boolean, bottom: Boolean) = drawBehind {
    val stroke = 1.dp.toPx()
    if (right) drawLine(line, Offset(size.width - stroke / 2, 0f), Offset(size.width - stroke / 2, size.height), stroke)
    if (bottom) drawLine(line, Offset(0f, size.height - stroke / 2), Offset(size.width, size.height - stroke / 2), stroke)
}

/** Sets the first column off from those that have gone under it. */
@Composable
private fun Modifier.castsShadow(over: () -> Boolean): Modifier {
    val dark = Color.Black.copy(alpha = if (SealbookTheme.colors.isDark) 0.42f else 0.13f)
    return drawBehind {
        if (!over()) return@drawBehind
        val end = size.width + SHADOW.toPx()
        drawRect(
            brush = Brush.horizontalGradient(listOf(dark, Color.Transparent), startX = size.width, endX = end),
            topLeft = Offset(size.width, 0f),
            size = Size(end - size.width, size.height),
        )
    }
}

/** Where a cell goes on the grid. One that [stays] keeps its place on the screen as the rest scroll. */
private class GridCell(val cell: NoteTables.Placed, val stays: Boolean) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = this@GridCell
}

/**
 * Lays cells on a grid where a cell may span several columns and rows. A row is
 * as tall as its tallest single-row cell (or its layout height); a merged cell
 * that needs more grows its last row.
 */
@Composable
private fun TableGrid(
    /** Where each column starts, and the last one ends, in pixels. */
    edges: List<Int>,
    rowCount: Int,
    minHeights: Map<Int, Int>,
    scrolled: () -> Int,
    content: @Composable () -> Unit,
) {
    Layout(content = content) { measurables, _ ->
        fun left(cell: NoteTables.Placed) = edges[minOf(edges.lastIndex, cell.columns.first)]
        fun widthOf(cell: NoteTables.Placed) = edges[minOf(edges.lastIndex, cell.columns.last + 1)] - left(cell)
        val placed = measurables.map { it to (it.parentData as GridCell) }
        val heights = IntArray(rowCount) { (minHeights[it] ?: 0).dp.roundToPx() }
        val natural = placed.map { (measurable, at) -> measurable.maxIntrinsicHeight(widthOf(at.cell)) }
        placed.forEachIndexed { i, (_, at) ->
            if (at.cell.rows.first == at.cell.rows.last) heights[at.cell.row] = maxOf(heights[at.cell.row], natural[i])
        }
        placed.forEachIndexed { i, (_, at) ->
            val short = natural[i] - at.cell.rows.sumOf { heights[it] }
            if (short > 0) heights[at.cell.rows.last] += short
        }
        val tops = heights.runningFold(0) { top, height -> top + height }
        val cells = placed.map { (measurable, at) ->
            measurable.measure(Constraints.fixed(widthOf(at.cell), tops[at.cell.rows.last + 1] - tops[at.cell.row])) to at
        }
        layout(edges.last(), tops.last()) {
            cells.forEach { (cell, at) ->
                if (at.stays) {
                    cell.placeWithLayer(left(at.cell), tops[at.cell.row], zIndex = 1f) { translationX = scrolled().toFloat() }
                } else {
                    cell.place(left(at.cell), tops[at.cell.row])
                }
            }
        }
    }
}

@Composable
private fun TableCell(
    cell: NoteTables.Placed,
    /** What is typed here, while the cursor is. */
    typed: TextFieldValue?,
    covered: Int,
    readOnly: Boolean,
    align: Markdown.Align?,
    palette: MarkdownPalette,
    onFocus: () -> Unit,
    onEdit: (TextFieldValue) -> Unit,
    found: FoundHere,
    onOpenLink: (String) -> Unit,
    modifier: Modifier,
) {
    val focusManager = LocalFocusManager.current
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // The cursor is put in a cell by a tap, and by what a table menu did to the one it was in.
    LaunchedEffect(typed != null) { if (typed != null && !focused) focus.requestFocus() }

    val cache = remember { cellSpans() }
    val transformation = remember(palette, focused, found) {
        MarkdownVisualTransformation(palette, cache, if (focused) 0..Int.MAX_VALUE else null, found = found)
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val visibility = remember { BringIntoViewRequester() }
    RevealMatch(found, focused, { layout }, visibility)
    val around = with(LocalDensity.current) { CELL_SIDE.toPx() }
    LaunchedEffect(covered) {
        val text = layout?.size
        if (typed == null || covered == 0 || text == null) return@LaunchedEffect
        visibility.bringIntoView(Rect(-around, -around, text.width + around, text.height + around + covered))
    }
    val currentOpen by rememberUpdatedState(onOpenLink)

    Box(
        modifier = modifier
            // The room around the text is the cell's too.
            .pointerInput(Unit) { detectTapGestures { focus.requestFocus() } }
            .then(if (focused) Modifier.border(1.5.dp, palette.accent) else Modifier),
    ) {
        BasicTextField(
            value = typed ?: remember(cell.raw) { TextFieldValue(cell.raw) },
            readOnly = readOnly,
            onValueChange = { next ->
                val line = next.text.filterNot { it == '\n' || it == '\r' }
                fun within(offset: Int) = offset.coerceAtMost(line.length)
                // Passed on as it is where it can be, so the keyboard keeps its composition.
                onEdit(
                    if (line.length == next.text.length) {
                        next
                    } else {
                        TextFieldValue(line, TextRange(within(next.selection.start), within(next.selection.end)))
                    },
                )
            },
            textStyle = cellStyle(header = cell.row == 0).copy(
                color = palette.text,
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
                .fillMaxSize()
                .padding(horizontal = CELL_SIDE, vertical = 8.dp)
                .bringIntoViewRequester(visibility)
                .opensLinks({ layout }, editable = { focused && !readOnly }, onOpen = { currentOpen(it) })
                .focusRequester(focus)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocus()
                },
        )
    }
}
