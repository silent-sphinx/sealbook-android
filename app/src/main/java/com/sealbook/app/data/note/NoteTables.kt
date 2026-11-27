package com.sealbook.app.data.note

import com.sealbook.app.data.note.Markdown.Align

/**
 * Edits to one pipe table's source.
 *
 * Each edit rewrites only the lines it has to, so a table the user does not
 * touch, and the layout comment the web keeps its fills and heights in, come
 * back byte for byte. Rows are addressed as the layout comment does: the header
 * is row 0 and the first body row is row 1.
 */
object NoteTables {

    data class Cell(val raw: String, val span: Int)

    data class Model(
        val align: List<Align?>,
        val header: List<Cell>,
        val rows: List<List<Cell>>,
        val layout: Markdown.TableLayout,
        val hasLayoutLine: Boolean,
    ) {
        val columns: Int get() = align.size
    }

    /** What the toolbar's table block inserts, so the editor can find it again. */
    const val TEMPLATE = "| Column | Column |\n| --- | --- |\n|  |  |"

    fun read(source: String): Model? {
        val table = Markdown.parse(source).firstOrNull() as? Markdown.Block.Table ?: return null
        val last = source.split("\n").lastOrNull()
        return Model(
            align = table.align,
            header = table.header.map { Cell(it.raw, it.span) },
            rows = table.rows.map { row -> row.map { Cell(it.raw, it.span) } },
            layout = table.layout,
            hasLayoutLine = Markdown.readTableLayout(last) != null,
        )
    }

    private fun escape(raw: String): String = raw.replace("|", "\\|")

    /** `| a | b ||`: a cell wider than one column is written with a doubled pipe. */
    private fun row(cells: List<Cell>): String =
        cells.joinToString("", prefix = "|") { cell ->
            val text = escape(cell.raw.trim().replace("\n", " "))
            (if (text.isEmpty()) "  " else " $text ") + "|" + "|".repeat(cell.span - 1)
        }

    private fun delimiter(align: List<Align?>): String =
        align.joinToString(" | ", prefix = "| ", postfix = " |") {
            when (it) {
                Align.LEFT -> ":---"
                Align.CENTER -> ":---:"
                Align.RIGHT -> "---:"
                null -> "---"
            }
        }

    /** The lines of the table proper, with the layout comment split off. */
    private fun body(source: String, model: Model): MutableList<String> {
        val lines = source.split("\n").toMutableList()
        if (model.hasLayoutLine) lines.removeAt(lines.size - 1)
        return lines
    }

    /** The layout comment is rewritten only when the layout changed, so a kept one is untouched. */
    private fun withLayout(source: String, model: Model, lines: List<String>, layout: Markdown.TableLayout): String {
        val comment = if (layout == model.layout && model.hasLayoutLine) {
            source.substringAfterLast("\n")
        } else {
            Markdown.writeTableLayout(layout)
        }
        return (if (comment.isEmpty()) lines else lines + comment).joinToString("\n")
    }

    /** Sets one cell's text. [cell] counts cells in the row, not columns, since a cell can span several. */
    fun setCell(source: String, rowIndex: Int, cell: Int, text: String): String {
        val model = read(source) ?: return source
        val cells = if (rowIndex == 0) model.header else model.rows.getOrNull(rowIndex - 1) ?: return source
        if (cell !in cells.indices || cells[cell].raw == text.trim()) return source
        val lines = source.split("\n").toMutableList()
        val at = if (rowIndex == 0) 0 else rowIndex + 1
        lines[at] = row(cells.mapIndexed { i, c -> if (i == cell) c.copy(raw = text) else c })
        return lines.joinToString("\n")
    }

    /** Sets the fill of the cell at grid position [column] in [row], or clears it when [name] is null. */
    fun setFill(source: String, row: Int, column: Int, name: String?): String {
        val model = read(source) ?: return source
        val key = "$row.$column"
        if (model.layout.fills[key] == name) return source
        val fills = if (name == null) model.layout.fills - key else model.layout.fills + (key to name)
        return withLayout(source, model, body(source, model), model.layout.copy(fills = fills))
    }

    /** Sets a row's minimum height in pixels, or clears it when [height] is null. */
    fun setHeight(source: String, row: Int, height: Int?): String {
        val model = read(source) ?: return source
        if (model.layout.heights[row] == height) return source
        val heights = if (height == null) model.layout.heights - row else model.layout.heights + (row to height)
        return withLayout(source, model, body(source, model), model.layout.copy(heights = heights))
    }

    private fun rowSpanAt(model: Model, row: Int, position: Int): Int = model.layout.rowspans["$row.$position"] ?: 1

    /** The grid position a row's [cell]th cell starts at. */
    private fun startOf(cells: List<Cell>, cell: Int): Int = cells.take(cell).sumOf { it.span }

    private fun cellsOf(model: Model, row: Int): List<Cell>? =
        if (row == 0) model.header else model.rows.getOrNull(row - 1)

    private fun lineOf(row: Int): Int = if (row == 0) 0 else row + 1

    /** A cell can take its right neighbour when neither is merged downwards. */
    fun canMergeRight(source: String, row: Int, cell: Int): Boolean {
        val model = read(source) ?: return false
        val cells = cellsOf(model, row) ?: return false
        if (cell !in 0 until cells.size - 1) return false
        return rowSpanAt(model, row, startOf(cells, cell)) == 1 &&
            rowSpanAt(model, row, startOf(cells, cell + 1)) == 1
    }

    /** A single-column cell can take the cell below it, which must be a single-column cell too. */
    fun canMergeDown(source: String, row: Int, cell: Int): Boolean {
        val model = read(source) ?: return false
        val cells = cellsOf(model, row) ?: return false
        val own = cells.getOrNull(cell) ?: return false
        if (own.span != 1) return false
        val position = startOf(cells, cell)
        val below = row + rowSpanAt(model, row, position)
        val belowCells = cellsOf(model, below) ?: return false
        val index = belowCells.indices.firstOrNull { startOf(belowCells, it) == position } ?: return false
        return belowCells[index].span == 1
    }

    fun isMerged(source: String, row: Int, cell: Int): Boolean {
        val model = read(source) ?: return false
        val cells = cellsOf(model, row) ?: return false
        val own = cells.getOrNull(cell) ?: return false
        return own.span > 1 || rowSpanAt(model, row, startOf(cells, cell)) > 1
    }

    /** Joins a cell with the one to its right; the right one's text goes unless the left is empty. */
    fun mergeRight(source: String, row: Int, cell: Int): String {
        if (!canMergeRight(source, row, cell)) return source
        val model = read(source)!!
        val cells = cellsOf(model, row)!!
        val absorbed = startOf(cells, cell + 1)
        val kept = cells[cell]
        val merged = Cell(kept.raw.ifBlank { cells[cell + 1].raw }, kept.span + cells[cell + 1].span)
        val next = cells.toMutableList().also {
            it[cell] = merged
            it.removeAt(cell + 1)
        }
        val lines = body(source, model)
        lines[lineOf(row)] = row(next)
        val layout = model.layout.copy(
            fills = model.layout.fills - "$row.$absorbed",
            rowspans = model.layout.rowspans - "$row.$absorbed",
        )
        return withLayout(source, model, lines, layout)
    }

    /** Joins a cell with the one below it; the covered cell is emptied, as the web leaves it. */
    fun mergeDown(source: String, row: Int, cell: Int): String {
        if (!canMergeDown(source, row, cell)) return source
        val model = read(source)!!
        val cells = cellsOf(model, row)!!
        val position = startOf(cells, cell)
        val own = rowSpanAt(model, row, position)
        val below = row + own
        val belowCells = cellsOf(model, below)!!
        val index = belowCells.indices.first { startOf(belowCells, it) == position }
        val extra = rowSpanAt(model, below, position)
        val lines = body(source, model)
        lines[lineOf(below)] = row(belowCells.mapIndexed { i, c -> if (i == index) c.copy(raw = "") else c })
        val rowspans = (model.layout.rowspans - "$below.$position") + ("$row.$position" to own + extra)
        val layout = model.layout.copy(
            fills = model.layout.fills - "$below.$position",
            rowspans = rowspans,
        )
        return withLayout(source, model, lines, layout)
    }

    /** Undoes both kinds of merge on a cell: it becomes single again and the cells it covered come back empty. */
    fun unmerge(source: String, row: Int, cell: Int): String {
        val model = read(source) ?: return source
        val cells = cellsOf(model, row) ?: return source
        val own = cells.getOrNull(cell) ?: return source
        val position = startOf(cells, cell)
        val lines = body(source, model)
        if (own.span > 1) {
            val next = cells.toMutableList()
            next[cell] = own.copy(span = 1)
            next.addAll(cell + 1, List(own.span - 1) { Cell("", 1) })
            lines[lineOf(row)] = row(next)
        }
        val layout = model.layout.copy(rowspans = model.layout.rowspans - "$row.$position")
        return withLayout(source, model, lines, layout)
    }

    private fun shiftRow(key: String, from: Int, by: Int): String {
        val r = key.substringBefore('.').toInt()
        return if (r >= from) "${r + by}.${key.substringAfter('.')}" else key
    }

    private fun shiftColumn(key: String, from: Int, by: Int): String {
        val c = key.substringAfter('.').toInt()
        return if (c >= from) "${key.substringBefore('.')}.${c + by}" else key
    }

    /** Inserts an empty body row so it becomes row [at] (1 is the first body row); the default appends. */
    fun addRow(source: String, at: Int? = null): String {
        val model = read(source) ?: return source
        val index = (at ?: (model.rows.size + 1)).coerceIn(1, model.rows.size + 1)
        val lines = body(source, model)
        lines.add(index + 1, row(List(model.columns) { Cell("", 1) }))
        val layout = if (index > model.rows.size) model.layout else Markdown.TableLayout(
            heights = model.layout.heights.mapKeys { (r, _) -> if (r >= index) r + 1 else r },
            fills = model.layout.fills.mapKeys { (k, _) -> shiftRow(k, index, 1) },
            rowspans = model.layout.rowspans.mapKeys { (k, _) -> shiftRow(k, index, 1) },
            widths = model.layout.widths,
        )
        return withLayout(source, model, lines, layout)
    }

    /** Inserts an empty column at grid position [at]; a cell spanning that position is widened instead. */
    fun addColumn(source: String, at: Int? = null): String {
        val model = read(source) ?: return source
        val position = (at ?: model.columns).coerceIn(0, model.columns)

        fun widened(cells: List<Cell>): List<Cell> {
            val out = mutableListOf<Cell>()
            var start = 0
            var added = false
            for (cell in cells) {
                if (!added && start == position) { out += Cell("", 1); added = true }
                out += if (!added && position > start && position < start + cell.span) {
                    added = true
                    cell.copy(span = cell.span + 1)
                } else cell
                start += cell.span
            }
            if (!added) out += Cell("", 1)
            return out
        }

        val align = model.align.toMutableList<Align?>().also { it.add(position, null) }
        val lines = mutableListOf(row(widened(model.header)), delimiter(align))
        model.rows.forEach { lines += row(widened(it)) }
        val layout = if (position >= model.columns) model.layout else Markdown.TableLayout(
            heights = model.layout.heights,
            fills = model.layout.fills.mapKeys { (k, _) -> shiftColumn(k, position, 1) },
            rowspans = model.layout.rowspans.mapKeys { (k, _) -> shiftColumn(k, position, 1) },
            widths = model.layout.widths.mapKeys { (c, _) -> if (c >= position) c + 1 else c },
        )
        return withLayout(source, model, lines, layout)
    }

    /** Drops body row [at] (the default is the last); a table keeps at least one. */
    fun removeRow(source: String, at: Int? = null): String {
        val model = read(source) ?: return source
        if (model.rows.size <= 1) return source
        val gone = (at ?: model.rows.size).coerceIn(1, model.rows.size)
        val lines = body(source, model)
        lines.removeAt(gone + 1)
        val layout = Markdown.TableLayout(
            heights = model.layout.heights.filterKeys { it != gone }.mapKeys { (r, _) -> if (r > gone) r - 1 else r },
            fills = model.layout.fills.filterKeys { it.substringBefore('.').toInt() != gone }
                .mapKeys { (k, _) -> shiftRow(k, gone + 1, -1) },
            rowspans = model.layout.rowspans.filterKeys { it.substringBefore('.').toInt() != gone }
                .mapKeys { (k, _) -> shiftRow(k, gone + 1, -1) },
            widths = model.layout.widths,
        )
        return withLayout(source, model, lines, layout)
    }

    /** Drops grid column [at] (the default is the last); a table keeps at least one. */
    fun removeColumn(source: String, at: Int? = null): String {
        val model = read(source) ?: return source
        val columns = model.columns
        if (columns <= 1) return source
        val gone = (at ?: (columns - 1)).coerceIn(0, columns - 1)

        fun trimmed(cells: List<Cell>): List<Cell> {
            val out = mutableListOf<Cell>()
            var start = 0
            for (cell in cells) {
                val covers = gone >= start && gone < start + cell.span
                if (!covers) out += cell else if (cell.span > 1) out += cell.copy(span = cell.span - 1)
                start += cell.span
            }
            return out
        }

        val lines = mutableListOf(row(trimmed(model.header)), delimiter(model.align.filterIndexed { i, _ -> i != gone }))
        model.rows.forEach { lines += row(trimmed(it)) }
        val layout = Markdown.TableLayout(
            heights = model.layout.heights,
            fills = model.layout.fills.filterKeys { it.substringAfter('.').toInt() != gone }
                .mapKeys { (k, _) -> shiftColumn(k, gone + 1, -1) },
            rowspans = model.layout.rowspans.filterKeys { it.substringAfter('.').toInt() != gone }
                .mapKeys { (k, _) -> shiftColumn(k, gone + 1, -1) },
            widths = model.layout.widths.filterKeys { it != gone }.mapKeys { (c, _) -> if (c > gone) c - 1 else c },
        )
        return withLayout(source, model, lines, layout)
    }

    /** The narrowest a column is drawn, in dp, where there is room for every one to be. */
    private const val COMFORTABLE = 64f

    /** The narrowest with many columns, past which the table scrolls sideways. */
    private const val NARROWEST = 48f

    /**
     * Widths in dp for [columns] columns in [available] dp, from the shares a
     * layout comment gives them. The web and desktop apps size columns by the
     * same rule.
     */
    fun fitColumns(shares: Map<Int, Int>, columns: Int, available: Float): List<Float> {
        val minimum = (available / columns).coerceIn(NARROWEST, COMFORTABLE)
        if (columns * minimum >= available) return List(columns) { minimum }

        val listed = (0 until columns).mapNotNull { shares[it] }
        val average = if (listed.isEmpty()) 1f else listed.sum().toFloat() / listed.size
        val weights = List(columns) { shares[it]?.toFloat() ?: average }
        // Columns too narrow at their share are held at the minimum, and the
        // rest share what is left.
        val held = mutableSetOf<Int>()
        while (true) {
            val spare = available - held.size * minimum
            val total = weights.filterIndexed { i, _ -> i !in held }.sum()
            val widths = List(columns) { if (it in held) minimum else spare * weights[it] / total }
            val narrow = (0 until columns).filter { it !in held && widths[it] < minimum }
            if (narrow.isEmpty()) return widths
            held += narrow
        }
    }
}
