package com.sealbook.app.data.note

import java.net.URI

/**
 * A very small markdown subset, parsed to a tree of plain objects.
 *
 * Mirrors `sealbook-web/src/lib/markdown.ts`, including the table sidecar: the
 * two clients read the same note bodies, so a construct one renders and the
 * other flattens is a note that looks different depending on the device.
 */
object Markdown {

    sealed interface Inline {
        data class Text(val text: String) : Inline
        data class Strong(val children: List<Inline>) : Inline
        data class Em(val children: List<Inline>) : Inline
        data class Strike(val children: List<Inline>) : Inline
        data class Code(val text: String) : Inline
        data object Break : Inline
        data class Link(val href: String, val children: List<Inline>) : Inline
        /** A note photo, `![alt](attachment:<id>)`, resolved against the note's attachments. */
        data class Image(val attachmentId: String, val alt: String) : Inline
    }

    enum class Align { LEFT, CENTER, RIGHT }

    /**
     * A cell fill. Named rather than free colour: the sidecar is rewritten from
     * the editor, so an arbitrary value would be an unchecked string on its way
     * into a style.
     */
    val TABLE_FILLS = listOf("grey", "red", "amber", "green", "blue", "purple")

    /**
     * Table presentation the pipe grammar cannot spell, carried in a trailing
     * comment so every other reader renders the table and ignores this. Keys are
     * row indices, or `row.column` positions with the header as row 0.
     */
    data class TableLayout(
        val heights: Map<Int, Int> = emptyMap(),
        val fills: Map<String, String> = emptyMap(),
        val rowspans: Map<String, Int> = emptyMap(),
        /**
         * Each grid column's share of the table's width, relative to the
         * others, as pixels would not suit every screen. A column without one
         * takes the average of those that have one.
         */
        val widths: Map<Int, Int> = emptyMap(),
    )

    data class TableCell(
        val children: List<Inline>,
        /** Markdown source of the cell, for an editor to put back. */
        val raw: String,
        /** Columns covered. Above 1 only for a cell written with a doubled pipe. */
        val span: Int,
    )

    data class ListItem(
        val children: List<Inline>,
        val task: Boolean = false,
        val checked: Boolean = false,
        /** Source line of this item's marker, for writing a checkbox back. */
        val line: Int? = null,
        val blocks: List<Block> = emptyList(),
    )

    sealed interface Block {
        data class Heading(val level: Int, val children: List<Inline>) : Block
        data class Paragraph(val children: List<Inline>) : Block
        data class Bullets(
            val ordered: Boolean,
            val start: Int,
            val items: List<ListItem>,
        ) : Block
        data class Quote(val blocks: List<Block>) : Block
        data class Code(val language: String?, val text: String) : Block
        data class Table(
            val align: List<Align?>,
            val header: List<TableCell>,
            val rows: List<List<TableCell>>,
            val layout: TableLayout,
            val from: Int?,
            val to: Int?,
        ) : Block
        data object Rule : Block
    }

    /**
     * Base for resolving a relative link. A fixed default keeps the parser pure,
     * so it gives the same answer wherever it runs.
     */
    const val PARSE_BASE = "https://sealbook.invalid/"

    /** Deeper than this and `>>>>>` stays literal, so input cannot drive recursion. */
    private const val QUOTE_DEPTH_LIMIT = 4

    /** Deeper than this and an indented item joins its parent's level instead. */
    private const val LIST_DEPTH_LIMIT = 6

    private const val ESCAPABLE = "\\`*_~[]()#>!+-.|"

    fun parse(source: String, base: String = PARSE_BASE): List<Block> {
        val lines = source.replace(Regex("\r\n?"), "\n").split("\n")
        return parseBlocks(lines, base, 1, 0)
    }

    private val HEADING = Regex("^ {0,3}(#{1,6})[ \t]+(.*)$")
    private val HEADING_START = Regex("^ {0,3}#{1,6}[ \t]+")
    private val QUOTE_START = Regex("^ {0,3}>")
    private val QUOTE_STRIP = Regex("^ {0,3}>[ \t]?")
    private val TRAILING_HASHES = Regex("[ \t]+#+[ \t]*$")

    /**
     * [lineBase] maps `lines[i]` to source line `lineBase + i`, and is null where
     * that mapping does not hold: inside a quote the markers are stripped first,
     * so an index into these lines does not address the source's own text.
     */
    private fun parseBlocks(
        lines: List<String>,
        base: String,
        depth: Int,
        lineBase: Int?,
    ): List<Block> {
        val blocks = mutableListOf<Block>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) {
                i += 1
                continue
            }

            val fence = fenceMarker(line)
            if (fence != null) {
                val language = line.trim().substring(fence.length).trim().ifEmpty { null }
                val body = mutableListOf<String>()
                i += 1
                // An unterminated fence runs to the end of the input rather than
                // swallowing the rest of the note.
                while (i < lines.size) {
                    val closing = fenceMarker(lines[i])
                    // Only a run of the same character and at least as long closes
                    // the block, so a shorter fence inside it is content.
                    if (closing != null && closing.char == fence.char && closing.length >= fence.length) break
                    body.add(lines[i])
                    i += 1
                }
                if (i < lines.size) i += 1
                blocks.add(Block.Code(language, body.joinToString("\n")))
                continue
            }

            val heading = HEADING.find(line)
            if (heading != null) {
                blocks.add(
                    Block.Heading(
                        level = heading.groupValues[1].length,
                        children = parseInline(
                            heading.groupValues[2].replace(TRAILING_HASHES, ""),
                            base,
                            false,
                        ),
                    )
                )
                i += 1
                continue
            }

            // Before the list rule, so `- - -` is a break rather than a one-item list.
            if (isThematicBreak(line)) {
                blocks.add(Block.Rule)
                i += 1
                continue
            }

            if (QUOTE_START.containsMatchIn(line)) {
                val quoted = mutableListOf<String>()
                // Lazy continuation, but only for plain text: a heading or list
                // after a quoted line starts its own block.
                while (
                    i < lines.size &&
                    (QUOTE_START.containsMatchIn(lines[i]) ||
                        (quoted.isNotEmpty() && lines[i].isNotBlank() && !startsBlock(lines[i])))
                ) {
                    quoted.add(lines[i].replace(QUOTE_STRIP, ""))
                    i += 1
                }
                if (depth >= QUOTE_DEPTH_LIMIT) {
                    blocks.add(Block.Paragraph(parseInline(quoted.joinToString("\n"), base, false)))
                } else {
                    blocks.add(Block.Quote(parseBlocks(quoted, base, depth + 1, null)))
                }
                continue
            }

            val item = listItem(line)
            if (item != null) {
                val items = mutableListOf<ListItem>()
                val ordered = item.ordered
                val start = item.start
                val baseIndent = item.indent
                while (i < lines.size) {
                    val current = listItem(lines[i])
                    // Indented past the first marker, so the run belongs under the
                    // item above rather than beside it.
                    if (
                        current != null &&
                        current.indent > baseIndent &&
                        items.isNotEmpty() &&
                        depth < LIST_DEPTH_LIMIT &&
                        !isThematicBreak(lines[i])
                    ) {
                        val from = i
                        while (i < lines.size) {
                            val nested = listItem(lines[i])
                            if (nested != null && nested.indent > baseIndent && !isThematicBreak(lines[i])) {
                                i += 1
                                continue
                            }
                            if (lines[i].isBlank()) {
                                val next = lines.getOrNull(i + 1)
                                val following = next?.let { listItem(it) }
                                if (following != null && following.indent > baseIndent && !isThematicBreak(next)) {
                                    i += 1
                                    continue
                                }
                            }
                            break
                        }
                        // Dedented, so the nested run parses against its own left
                        // edge, but the line mapping is kept: only leading
                        // whitespace was removed.
                        val nestedBlocks = parseBlocks(
                            dedent(lines.subList(from, i)),
                            base,
                            depth + 1,
                            if (lineBase == null) null else lineBase + from,
                        )
                        val last = items.removeAt(items.size - 1)
                        items.add(last.copy(blocks = last.blocks + nestedBlocks))
                        continue
                    }
                    if (current != null && current.ordered == ordered && !isThematicBreak(lines[i])) {
                        items.add(
                            toListItem(current.text, base, if (lineBase == null) null else lineBase + i)
                        )
                        i += 1
                        continue
                    }
                    // One blank line between items keeps the list together;
                    // anything else ends it.
                    if (lines[i].isBlank()) {
                        val next = lines.getOrNull(i + 1)
                        val following = next?.let { listItem(it) }
                        if (following != null && following.ordered == ordered && !isThematicBreak(next)) {
                            i += 1
                            continue
                        }
                    }
                    break
                }
                blocks.add(Block.Bullets(ordered, start, items))
                continue
            }

            val table = readTable(lines, i, base, lineBase)
            if (table != null) {
                blocks.add(table.first)
                i = table.second
                continue
            }

            val paragraph = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank() && !startsBlock(lines[i])) {
                paragraph.add(lines[i])
                i += 1
            }
            if (paragraph.isEmpty()) {
                // Defensive: a line that claims to start a block but reached no
                // branch above would otherwise loop for ever.
                paragraph.add(lines[i])
                i += 1
            }
            blocks.add(Block.Paragraph(parseInline(paragraph.joinToString("\n"), base, false)))
        }
        return blocks
    }

    private fun startsBlock(line: String): Boolean =
        fenceMarker(line) != null ||
            HEADING_START.containsMatchIn(line) ||
            QUOTE_START.containsMatchIn(line) ||
            isThematicBreak(line) ||
            listItem(line) != null

    private data class Fence(val char: Char, val length: Int)

    /** The fence a line opens: which character, and how long the run is. */
    private fun fenceMarker(line: String): Fence? {
        val trimmed = line.trimStart()
        val char = trimmed.firstOrNull() ?: return null
        if (char != '`' && char != '~') return null
        var length = 0
        while (length < trimmed.length && trimmed[length] == char) length += 1
        return if (length >= 3) Fence(char, length) else null
    }

    /**
     * Three or more of the same marker, spaces allowed between. Scanned rather
     * than matched, so a line of fifty thousand asterisks cannot make a
     * quantifier backtrack.
     */
    private fun isThematicBreak(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.length < 3) return false
        val marker = trimmed[0]
        if (marker != '-' && marker != '*' && marker != '_') return false
        var count = 0
        for (char in trimmed) {
            when {
                char == marker -> count += 1
                char != ' ' && char != '\t' -> return false
            }
        }
        return count >= 3
    }

    private data class RawItem(
        val ordered: Boolean,
        val start: Int,
        val text: String,
        val indent: Int,
    )

    private val BULLET = Regex("^([ \t]*)([-*+])[ \t]+(.*)$")
    private val NUMBERED = Regex("^([ \t]*)(\\d{1,9})[.)][ \t]+(.*)$")

    private fun listItem(line: String): RawItem? {
        BULLET.find(line)?.let {
            return RawItem(false, 1, it.groupValues[3], columnWidth(it.groupValues[1]))
        }
        NUMBERED.find(line)?.let {
            return RawItem(
                true,
                it.groupValues[2].toIntOrNull() ?: 1,
                it.groupValues[3],
                columnWidth(it.groupValues[1]),
            )
        }
        return null
    }

    /** Leading whitespace as columns, a tab advancing to the next multiple of four. */
    internal fun columnWidth(indent: String): Int {
        var width = 0
        for (char in indent) width = if (char == '\t') width + 4 - (width % 4) else width + 1
        return width
    }

    /**
     * Removes the whitespace prefix every written line in the run shares, so a
     * nested list parses against its own left edge. Only leading whitespace
     * goes, so line indexes into the run still address the same source lines.
     */
    private fun dedent(lines: List<String>): List<String> {
        var prefix: String? = null
        for (line in lines) {
            if (line.isBlank()) continue
            val indent = line.takeWhile { it == ' ' || it == '\t' }
            if (prefix == null) {
                prefix = indent
                continue
            }
            var shared = 0
            while (shared < prefix.length && shared < indent.length && prefix[shared] == indent[shared]) {
                shared += 1
            }
            prefix = prefix.substring(0, shared)
        }
        val shared = prefix
        if (shared.isNullOrEmpty()) return lines
        return lines.map { if (it.startsWith(shared)) it.substring(shared.length) else it.trimStart() }
    }

    private val TASK = Regex("^\\[([ xX])\\][ \t]+(.*)$")

    private fun toListItem(text: String, base: String, line: Int?): ListItem {
        val task = TASK.find(text)
        if (task != null) {
            return ListItem(
                children = parseInline(task.groupValues[2], base, false),
                task = true,
                checked = task.groupValues[1].lowercase() == "x",
                line = line,
            )
        }
        return ListItem(children = parseInline(text, base, false), line = line)
    }

    private data class RawCell(val text: String, var span: Int)

    /**
     * A GFM pipe table: a header row, a delimiter row describing exactly those
     * columns, then rows until a blank line or another block.
     *
     * Like GFM, this does not interrupt a paragraph: a table that could cut a
     * paragraph in half would make every line containing a pipe ambiguous.
     */
    private fun readTable(
        lines: List<String>,
        start: Int,
        base: String,
        lineBase: Int?,
    ): Pair<Block, Int>? {
        val header = splitRow(lines[start]) ?: return null
        val delimiter = lines.getOrNull(start + 1) ?: return null
        val align = delimiterAlignments(delimiter) ?: return null
        val columns = align.size
        val headerCells = cellsWithSpans(header)
        if (headerCells.sumOf { it.span } != columns) return null

        val rows = mutableListOf<List<TableCell>>()
        var i = start + 2
        while (i < lines.size && lines[i].isNotBlank() && !startsBlock(lines[i])) {
            val cells = splitRow(lines[i]) ?: break
            rows.add(fitRow(cellsWithSpans(cells), columns).map { toTableCell(it, base) })
            i += 1
        }

        val layout = readTableLayout(lines.getOrNull(i))
        if (layout != null) i += 1

        return Block.Table(
            align = align,
            header = headerCells.map { toTableCell(it, base) },
            rows = rows,
            layout = layout ?: TableLayout(),
            from = lineBase?.plus(start),
            to = lineBase?.plus(i),
        ) to i
    }

    private val TABLE_LAYOUT =
        Regex("^[ \t]*<!--[ \t]*sealbook:table[ \t]*(.*?)[ \t]*-->[ \t]*$")
    private val INDEX = Regex("^\\d+$")
    private val POSITION = Regex("^\\d+\\.\\d+$")

    /**
     * `<!-- sealbook:table h=0:44 bg=1.2:amber rs=1.0:2 w=0:600,1:400 -->`, the line a table
     * may be followed by. Each key holds a comma-separated list of
     * `index:value`, and anything unreadable is dropped rather than failing the
     * line, so a note written by a later version loses the attribute instead of
     * growing a stray paragraph.
     */
    fun readTableLayout(line: String?): TableLayout? {
        if (line == null) return null
        val match = TABLE_LAYOUT.find(line) ?: return null

        val heights = mutableMapOf<Int, Int>()
        val fills = mutableMapOf<String, String>()
        val rowspans = mutableMapOf<String, Int>()
        val widths = mutableMapOf<Int, Int>()
        for (group in match.groupValues[1].split(Regex("[ \t]+"))) {
            val split = group.indexOf('=')
            if (split < 1) continue
            val key = group.substring(0, split)
            for (entry in group.substring(split + 1).split(",")) {
                val at = entry.indexOf(':')
                if (at < 1) continue
                val index = entry.substring(0, at)
                val value = entry.substring(at + 1)
                when {
                    key == "h" && INDEX.matches(index) -> {
                        val height = value.toIntOrNull()
                        if (height != null && height in 1..2000) heights[index.toInt()] = height
                    }
                    key == "bg" && POSITION.matches(index) -> {
                        if (value in TABLE_FILLS) fills[index] = value
                    }
                    key == "rs" && POSITION.matches(index) -> {
                        val span = value.toIntOrNull()
                        if (span != null && span in 2..1000) rowspans[index] = span
                    }
                    key == "w" && INDEX.matches(index) && INDEX.matches(value) -> {
                        val share = value.toIntOrNull()
                        val column = index.toIntOrNull()
                        if (column != null && share != null && share in 1..1000) widths[column] = share
                    }
                }
            }
        }
        return TableLayout(heights, fills, rowspans, widths)
    }

    /** The sidecar for a table, or an empty string where it would carry nothing. */
    fun writeTableLayout(layout: TableLayout): String {
        fun list(entries: List<Pair<String, Any>>): String =
            entries.joinToString(",") { "${it.first}:${it.second}" }

        val groups = mutableListOf<String>()
        val heights = layout.heights.entries
            .sortedBy { it.key }
            .map { it.key.toString() to (it.value as Any) }
        if (heights.isNotEmpty()) groups.add("h=${list(heights)}")
        val fills = layout.fills.entries
            .sortedWith(byPosition())
            .map { it.key to (it.value as Any) }
        if (fills.isNotEmpty()) groups.add("bg=${list(fills)}")
        val rowspans = layout.rowspans.entries
            .sortedWith(byPosition())
            .map { it.key to (it.value as Any) }
        if (rowspans.isNotEmpty()) groups.add("rs=${list(rowspans)}")
        val widths = layout.widths.entries
            .sortedBy { it.key }
            .map { it.key.toString() to (it.value as Any) }
        if (widths.isNotEmpty()) groups.add("w=${list(widths)}")

        return if (groups.isEmpty()) "" else "<!-- sealbook:table ${groups.joinToString(" ")} -->"
    }

    private fun <V> byPosition(): Comparator<Map.Entry<String, V>> =
        Comparator { a, b ->
            val left = a.key.split(".").map { it.toIntOrNull() ?: 0 }
            val right = b.key.split(".").map { it.toIntOrNull() ?: 0 }
            val row = (left.getOrNull(0) ?: 0) - (right.getOrNull(0) ?: 0)
            if (row != 0) row else (left.getOrNull(1) ?: 0) - (right.getOrNull(1) ?: 0)
        }

    private fun toTableCell(cell: RawCell, base: String): TableCell {
        val raw = cell.text.trim()
        return TableCell(parseInline(raw, base, false), raw, cell.span)
    }

    /**
     * Folds the doubled pipes of `| spans two ||` into a span on the cell before
     * them. A zero-length segment is the only marker: `| a | | b |`, with a
     * space between the pipes, stays an ordinary empty cell.
     */
    private fun cellsWithSpans(segments: List<String>): List<RawCell> {
        val cells = mutableListOf<RawCell>()
        for (segment in segments) {
            if (segment.isEmpty() && cells.isNotEmpty()) {
                cells[cells.size - 1].span += 1
                continue
            }
            cells.add(RawCell(segment, 1))
        }
        return cells
    }

    /** Pads a short row and drops what runs past the header, spans included. */
    private fun fitRow(cells: List<RawCell>, columns: Int): List<RawCell> {
        val out = mutableListOf<RawCell>()
        var used = 0
        for (cell in cells) {
            if (used >= columns) break
            val span = minOf(cell.span, columns - used)
            out.add(RawCell(cell.text, span))
            used += span
        }
        while (used < columns) {
            out.add(RawCell("", 1))
            used += 1
        }
        return out
    }

    /**
     * One row's cells, split on unescaped pipes. A row has to carry at least
     * one, so a bare line of text cannot be read as a single-column table.
     */
    private fun splitRow(line: String): List<String>? {
        val trimmed = line.trim()
        if (!trimmed.contains("|")) return null
        var body = if (trimmed.startsWith("|")) trimmed.substring(1) else trimmed
        if (body.endsWith("|") && !body.endsWith("\\|")) body = body.dropLast(1)

        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var i = 0
        while (i < body.length) {
            if (body[i] == '\\' && i + 1 < body.length && body[i + 1] == '|') {
                cell.append('|')
                i += 2
                continue
            }
            if (body[i] == '|') {
                cells.add(cell.toString())
                cell.setLength(0)
                i += 1
                continue
            }
            cell.append(body[i])
            i += 1
        }
        cells.add(cell.toString())
        return cells
    }

    /**
     * `| --- | :-: |`: every cell dashes, with colons for alignment. Scanned
     * rather than matched, so a long line of dashes that is not a delimiter
     * cannot make a quantifier backtrack.
     */
    private fun delimiterAlignments(line: String): List<Align?>? {
        val cells = splitRow(line) ?: return null
        val align = mutableListOf<Align?>()
        for (cell in cells) {
            val text = cell.trim()
            val left = text.startsWith(":")
            val right = text.length > 1 && text.endsWith(":")
            val from = if (left) 1 else 0
            val to = if (right) text.length - 1 else text.length
            if (to <= from) return null
            for (i in from until to) {
                if (text[i] != '-') return null
            }
            align.add(
                when {
                    left && right -> Align.CENTER
                    left -> Align.LEFT
                    right -> Align.RIGHT
                    else -> null
                }
            )
        }
        return align
    }

    /**
     * Single-pass inline scanner. No regex with a nested quantifier runs over the
     * body: at an 8 MiB object ceiling, a lazily-quantified emphasis pattern
     * against many unmatched delimiters is a real hang.
     */
    private fun parseInline(source: String, base: String, inLink: Boolean): List<Inline> {
        val out = mutableListOf<Inline>()
        val buffer = StringBuilder()
        var i = 0
        // A closer that is absent after one position is absent after every later
        // one, so remembering the first failure is what keeps this linear.
        val noCloser = mutableMapOf<String, Int>()
        fun failed(key: String, from: Int): Boolean {
            val first = noCloser[key] ?: return false
            return from >= first
        }
        fun recordFailure(key: String, from: Int) {
            if (!noCloser.containsKey(key)) noCloser[key] = from
        }
        fun flush() {
            if (buffer.isNotEmpty()) {
                out.add(Inline.Text(buffer.toString()))
                buffer.setLength(0)
            }
        }

        while (i < source.length) {
            val char = source[i]

            // A trailing backslash is a hard break, the spelling written back.
            if (char == '\\' && source.getOrNull(i + 1) == '\n') {
                flush()
                out.add(Inline.Break)
                i += 2
                continue
            }

            if (char == '\\' && i + 1 < source.length && ESCAPABLE.contains(source[i + 1])) {
                buffer.append(source[i + 1])
                i += 2
                continue
            }

            if (char == '\n') {
                // Two trailing spaces are GFM's other hard break. Otherwise a
                // soft break is a space, so a wrapped paragraph reads as one.
                if (buffer.length >= 2 && buffer.endsWith("  ")) {
                    while (buffer.isNotEmpty() && buffer.last() == ' ') buffer.setLength(buffer.length - 1)
                    flush()
                    out.add(Inline.Break)
                } else {
                    buffer.append(' ')
                }
                i += 1
                continue
            }

            if (char == '`') {
                val run = runLength(source, i, '`')
                val key = "code:$run"
                val closing = if (failed(key, i + run)) -1 else findRun(source, i + run, '`', run)
                if (closing != -1) {
                    flush()
                    out.add(
                        Inline.Code(source.substring(i + run, closing).replace('\n', ' ').trim())
                    )
                    i = closing + run
                    continue
                }
                // The whole run is literal, so step over all of it.
                recordFailure(key, i + run)
                buffer.append(source, i, i + run)
                i += run
                continue
            }

            if (char == '~' && source.getOrNull(i + 1) == '~') {
                val closing = if (failed("~~", i + 2)) -1 else findDelimiter(source, i + 2, "~~", null)
                if (closing == -1) recordFailure("~~", i + 2)
                if (closing != -1) {
                    flush()
                    out.add(Inline.Strike(parseInline(source.substring(i + 2, closing), base, inLink)))
                    i = closing + 2
                    continue
                }
            }

            if (char == '*' || char == '_') {
                // Underscore does not pair inside a word, so `compose_portainer`
                // and `a_b_c` stay literal. Asterisk keeps the intraword
                // spelling GFM allows.
                val opens = char != '_' || !isWordChar(source.getOrNull(i - 1))
                val closes = { at: Int, length: Int ->
                    char != '_' || !isWordChar(source.getOrNull(at + length))
                }

                var handled = false
                if (opens && runLength(source, i, char) >= 3) {
                    val triple = "$char$char$char"
                    val from = i + 3
                    val closing = if (failed(triple, from)) {
                        -1
                    } else {
                        findDelimiter(source, from, triple) { at -> closes(at, 3) }
                    }
                    if (closing != -1 && closing > from) {
                        flush()
                        val children = parseInline(source.substring(from, closing), base, inLink)
                        out.add(Inline.Strong(listOf(Inline.Em(children))))
                        i = closing + 3
                        handled = true
                    } else {
                        recordFailure(triple, from)
                    }
                }
                if (handled) continue

                if (opens) {
                    val double = source.getOrNull(i + 1) == char
                    val delim = if (double) "$char$char" else "$char"
                    val from = i + delim.length
                    val closing = if (failed(delim, from)) {
                        -1
                    } else {
                        findDelimiter(source, from, delim) { at -> closes(at, delim.length) }
                    }
                    if (closing == -1) recordFailure(delim, from)
                    if (closing != -1 && closing > from) {
                        flush()
                        val children = parseInline(source.substring(from, closing), base, inLink)
                        out.add(if (double) Inline.Strong(children) else Inline.Em(children))
                        i = closing + delim.length
                        continue
                    }
                }
            }

            // `![alt](attachment:<id>)` is a note photo. Any other `![alt](url)`
            // degrades to the link form: a remote image would be blocked anyway,
            // and allowing a `data:` one invites the size ceiling.
            if (char == '!' && source.getOrNull(i + 1) == '[' && !inLink) {
                val image = readAttachmentImage(source, i)
                if (image != null) {
                    flush()
                    out.add(image.first)
                    i = image.second
                    continue
                }
                i += 1
                continue
            }

            if (char == '[' && !inLink) {
                // No `](` left in the body means no link can start here or later.
                if (failed("link", i) || source.indexOf("](", i) == -1) {
                    recordFailure("link", i)
                } else {
                    val link = readLink(source, i, base)
                    if (link != null) {
                        flush()
                        out.add(link.first)
                        i = link.second
                        continue
                    }
                }
            }

            if ((char == 'h' || char == 'H') && !inLink && isAutolinkStart(source, i)) {
                val end = urlEnd(source, i)
                val href = safeHref(source.substring(i, end), base)
                if (href != null) {
                    flush()
                    out.add(Inline.Link(href, listOf(Inline.Text(source.substring(i, end)))))
                    i = end
                    continue
                }
            }

            buffer.append(char)
            i += 1
        }

        flush()
        return out
    }

    /** Letters, digits and `_`, the characters an underscore may not pair between. */
    /** As the web's `readAttachmentImage`: null for any target but the attachment scheme. */
    private fun readAttachmentImage(source: String, start: Int): Pair<Inline, Int>? {
        val labelStart = start + 1
        val labelEnd = source.indexOf(']', labelStart + 1)
        if (labelEnd == -1 || source.getOrNull(labelEnd + 1) != '(') return null
        val close = source.indexOf(')', labelEnd + 2)
        if (close == -1) return null
        val target = source.substring(labelEnd + 2, close).trim()
        if (!target.startsWith(ATTACHMENT_SCHEME)) return null
        val id = target.removePrefix(ATTACHMENT_SCHEME).trim()
        if (id.isEmpty() || id.any { it.isWhitespace() || it == '(' || it == ')' }) return null
        return Inline.Image(id, source.substring(labelStart + 1, labelEnd)) to close + 1
    }

    const val ATTACHMENT_SCHEME = "attachment:"

    /**
     * The photos that have a source line to themselves, by line. One in a list,
     * a quote or a code block is left out, as its line is part of that block.
     */
    fun photoLines(source: String): Map<Int, Inline.Image> {
        val photos = mutableMapOf<Int, Inline.Image>()
        var open: Fence? = null
        var quoting = false
        source.split("\n").forEachIndexed { index, line ->
            val fence = fenceMarker(line)
            val within = open
            if (within != null) {
                if (fence != null && fence.char == within.char && fence.length >= within.length) open = null
                return@forEachIndexed
            }
            open = fence
            // A plain line straight after a quoted one is still part of the quote.
            quoting = QUOTE_START.containsMatchIn(line) || quoting && line.isNotBlank() && !startsBlock(line)
            if (quoting) return@forEachIndexed
            val text = line.trim()
            if (!text.startsWith("![")) return@forEachIndexed
            val (image, end) = readAttachmentImage(text, 0) ?: return@forEachIndexed
            if (end == text.length) photos[index] = image as Inline.Image
        }
        return photos
    }

    /** Every photo id the body shows, as the web's `attachmentIdsIn`. */
    fun attachmentIds(source: String): Set<String> {
        val ids = mutableSetOf<String>()
        eachInline(source) { if (it is Inline.Image) ids += it.attachmentId }
        return ids
    }

    /** Where every link in the body goes, which leaves out any it only quotes as code. */
    fun linkTargets(source: String): Set<String> {
        val targets = mutableSetOf<String>()
        eachInline(source) { if (it is Inline.Link) targets += it.href }
        return targets
    }

    private fun eachInline(source: String, visit: (Inline) -> Unit) {
        fun inlines(nodes: List<Inline>) {
            for (node in nodes) {
                visit(node)
                when (node) {
                    is Inline.Strong -> inlines(node.children)
                    is Inline.Em -> inlines(node.children)
                    is Inline.Strike -> inlines(node.children)
                    else -> {}
                }
            }
        }
        fun blocks(list: List<Block>) {
            for (block in list) when (block) {
                is Block.Heading -> inlines(block.children)
                is Block.Paragraph -> inlines(block.children)
                is Block.Quote -> blocks(block.blocks)
                is Block.Bullets -> block.items.forEach { inlines(it.children); blocks(it.blocks) }
                is Block.Table -> (listOf(block.header) + block.rows).forEach { row -> row.forEach { inlines(it.children) } }
                else -> {}
            }
        }
        blocks(parse(source))
    }

    private fun isWordChar(char: Char?): Boolean =
        char != null && (char.isLetterOrDigit() || char == '_')

    private fun runLength(source: String, start: Int, char: Char): Int {
        var n = 0
        while (start + n < source.length && source[start + n] == char) n += 1
        return n
    }

    /** The next run of exactly [length] backticks, so `` `a` `` nests correctly. */
    private fun findRun(source: String, from: Int, char: Char, length: Int): Int {
        var i = from
        while (i < source.length) {
            if (source[i] != char) {
                i += 1
                continue
            }
            val run = runLength(source, i, char)
            if (run == length) return i
            i += run
        }
        return -1
    }

    /**
     * The closing emphasis delimiter, skipping code spans so that a `*` inside
     * backticks cannot close emphasis opened outside them.
     */
    private fun findDelimiter(
        source: String,
        from: Int,
        delim: String,
        accept: ((Int) -> Boolean)?,
    ): Int {
        var i = from
        while (i < source.length) {
            if (source[i] == '\\') {
                i += 2
                continue
            }
            if (source[i] == '`') {
                val run = runLength(source, i, '`')
                val closing = findRun(source, i + run, '`', run)
                i = if (closing == -1) i + run else closing + run
                continue
            }
            if (source.startsWith(delim, i) && (accept == null || accept(i))) return i
            i += 1
        }
        return -1
    }

    private fun readLink(source: String, start: Int, base: String): Pair<Inline, Int>? {
        var depth = 0
        var i = start
        var labelEnd = -1
        while (i < source.length) {
            if (source[i] == '\\') {
                i += 2
                continue
            }
            if (source[i] == '[') {
                depth += 1
            } else if (source[i] == ']') {
                depth -= 1
                if (depth == 0) {
                    labelEnd = i
                    break
                }
            }
            i += 1
        }
        if (labelEnd == -1 || source.getOrNull(labelEnd + 1) != '(') return null
        val close = source.indexOf(')', labelEnd + 2)
        if (close == -1) return null
        val href = safeHref(source.substring(labelEnd + 2, close), base)
            ?: // A rejected target renders as its own source, visibly and
            // inertly, rather than as a link the reader might trust.
            return Inline.Text(source.substring(start, close + 1)) to (close + 1)
        return Inline.Link(
            href = href,
            children = parseInline(source.substring(start + 1, labelEnd), base, true),
        ) to (close + 1)
    }

    private fun isAutolinkStart(source: String, i: Int): Boolean {
        val before = source.getOrNull(i - 1)
        if (before != null && before.isLetterOrDigit()) return false
        val rest = source.substring(i, minOf(i + 8, source.length)).lowercase()
        return rest.startsWith("http://") || rest.startsWith("https://")
    }

    private fun urlEnd(source: String, start: Int): Int {
        var i = start
        while (i < source.length && !source[i].isWhitespace() && source[i] !in "<>\"'") i += 1
        while (i > start && source[i - 1] in ".,;:!?)]}") i -= 1
        return i
    }

    const val NOTE_LINK_PREFIX = "sealbook:note/"
    private val NOTE_LINK = Regex("$NOTE_LINK_PREFIX([A-Za-z0-9_-]+)")

    /** The id of the note [href] links to, or null when it goes anywhere else. */
    fun noteLinkId(href: String): String? = NOTE_LINK.matchEntire(href)?.groupValues?.get(1)

    /**
     * The only way a [Inline.Link] is created. An allow-list of schemes, so
     * `javascript:`, `data:`, `vbscript:`, `blob:` and anything exotic are
     * rejected without having to be enumerated.
     */
    fun safeHref(raw: String, base: String = PARSE_BASE): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it in "<>\"" }) return null
        // A link to another note, kept as written so that saving never breaks it.
        if (NOTE_LINK.matches(trimmed)) return trimmed
        return try {
            // Resolving against a base is what gives a relative target a scheme
            // to check; a bare `foo` would pass a naive prefix test.
            val url = URI(base).resolve(trimmed)
            when (url.scheme?.lowercase()) {
                "http", "https" -> withRootPath(url)
                "mailto" -> url.toString()
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** A bare origin gets the `/` that the web's URL parser writes, so both clients agree. */
    private fun withRootPath(url: URI): String {
        if (!url.rawPath.isNullOrEmpty() || url.rawAuthority == null) return url.toString()
        val query = url.rawQuery?.let { "?$it" }.orEmpty()
        val fragment = url.rawFragment?.let { "#$it" }.orEmpty()
        return "${url.scheme}://${url.rawAuthority}/$query$fragment"
    }

    /** Plain text of an inline tree, for a label that cannot carry elements. */
    fun inlineText(nodes: List<Inline>): String {
        val out = StringBuilder()
        for (node in nodes) {
            when (node) {
                is Inline.Text -> out.append(node.text)
                is Inline.Code -> out.append(node.text)
                is Inline.Break -> out.append(' ')
                is Inline.Strong -> out.append(inlineText(node.children))
                is Inline.Em -> out.append(inlineText(node.children))
                is Inline.Strike -> out.append(inlineText(node.children))
                is Inline.Link -> out.append(inlineText(node.children))
                is Inline.Image -> out.append(node.alt)
            }
        }
        return out.toString()
    }

    private val TASK_MARKER = Regex("^([ \t]*(?:[-*+]|\\d{1,9}[.)])[ \t]+)\\[([ xX])\\]")

    /**
     * Flips the checkbox on [ListItem.line], or returns [source] unchanged when
     * that line holds no task marker. Only the brackets change, so the rest of
     * the body is byte for byte what it was.
     */
    fun toggleTask(source: String, line: Int): String {
        val lines = source.split("\n").toMutableList()
        val text = lines.getOrNull(line) ?: return source
        val match = TASK_MARKER.find(text) ?: return source
        val mark = if (match.groupValues[2] == " ") "x" else " "
        lines[line] = match.groupValues[1] + "[$mark]" + text.substring(match.range.last + 1)
        return lines.joinToString("\n")
    }

    private val FENCED = Regex("```[\\s\\S]*?```")
    /** A fence whose end was cut off, which runs to the end as it does in [parse]. */
    private val OPEN_FENCE = Regex("^[ \t>]*```[^`\n]*(?:\n[\\s\\S]*)?\\z", RegexOption.MULTILINE)
    private val CODE_SPAN = Regex("`([^`]*)`")
    private val HEADING_MARKER = Regex("^[ \t]*#{1,6}[ \t]+", RegexOption.MULTILINE)
    private val QUOTE_MARKER = Regex("^[ \t]*>[ \t]?", RegexOption.MULTILINE)
    private val BULLET_MARKER = Regex("^[ \t]*[-*+][ \t]+(\\[[ xX]\\][ \t]+)?", RegexOption.MULTILINE)
    private val NUMBER_MARKER = Regex("^[ \t]*\\d{1,9}[.)][ \t]+", RegexOption.MULTILINE)
    private val RULE_LINE = Regex("^[-\t :|]+$", RegexOption.MULTILINE)
    private val LINK_FORM = Regex("!?\\[([^\\]]*)\\]\\([^)]*\\)")
    private val EMPHASIS = Regex("[*_~]")
    private val WHITESPACE = Regex("\\s+")

    /** Plain text for a list row preview: markers dropped, whitespace collapsed. */
    fun stripMarkdown(source: String): String =
        source.replace(Regex("\r\n?"), "\n")
            .replace(FENCED, " ")
            .replace(OPEN_FENCE, " ")
            .replace(CODE_SPAN, "$1")
            .replace(HEADING_MARKER, "")
            .replace(QUOTE_MARKER, "")
            .replace(BULLET_MARKER, "")
            .replace(NUMBER_MARKER, "")
            .replace(RULE_LINE, " ")
            .replace("|", " ")
            .replace(LINK_FORM, "$1")
            .replace(EMPHASIS, "")
            .replace(WHITESPACE, " ")
            .trim()

    /**
     * What stands in for the text of a body with no prose, so that only a blank
     * note has no preview: its code, or else the name of what it holds.
     */
    fun withoutProse(source: String): String {
        fun flatten(blocks: List<Block>): List<Block> = blocks.flatMap { block ->
            listOf(block) + when (block) {
                is Block.Bullets -> block.items.flatMap { flatten(it.blocks) }
                is Block.Quote -> flatten(block.blocks)
                else -> emptyList()
            }
        }
        val blocks = flatten(parse(source))
        val code = blocks.filterIsInstance<Block.Code>().joinToString(" ") { it.text }.replace(WHITESPACE, " ").trim()
        if (code.isNotEmpty()) return code
        if (attachmentIds(source).isNotEmpty()) return "Photo"
        return blocks.firstNotNullOfOrNull { block ->
            when (block) {
                is Block.Table -> "Table"
                is Block.Code -> "Code block"
                is Block.Rule -> "Divider"
                else -> null
            }
        }.orEmpty()
    }
}
