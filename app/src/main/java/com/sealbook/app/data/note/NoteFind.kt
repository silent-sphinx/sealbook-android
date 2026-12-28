package com.sealbook.app.data.note

import com.sealbook.app.data.note.MarkdownHighlight.Kind

/** Finds and replaces text in an open note as it reads, so not in syntax the editor hides, such as a link's address. */
object NoteFind {

    /** A table cell, by its row and its place among that row's cells. */
    data class Cell(val row: Int, val index: Int)

    /**
     * A match over [range] of a segment's text, or of the raw text of its [cell].
     * One that is not [whole] has hidden syntax inside, so it cannot be replaced.
     */
    data class Match(val segment: Int, val cell: Cell?, val range: IntRange, val whole: Boolean = true)

    private val HIDDEN = setOf(Kind.MARKER, Kind.TASK_BOX, Kind.TASK_DONE, Kind.TASK_LEAD, Kind.BULLET, Kind.RULE)

    fun matches(segments: List<NoteSegments.Segment>, query: String): List<Match> {
        if (query.isEmpty()) return emptyList()
        return segments.flatMapIndexed { at, segment ->
            when (segment) {
                is NoteSegments.Segment.Text -> hits(segment.text, query).map { match(at, null, it, query) }
                is NoteSegments.Segment.Table -> inTable(at, segment.text, query)
                is NoteSegments.Segment.Photo -> emptyList()
            }
        }
    }

    private fun inTable(at: Int, source: String, query: String): List<Match> {
        val table = NoteTables.read(source) ?: return emptyList()
        return (listOf(table.header) + table.rows).flatMapIndexed { row, cells ->
            cells.flatMapIndexed { index, cell ->
                hits(cell.raw, query, MarkdownHighlight.inline(cell.raw, 0)).map { match(at, Cell(row, index), it, query) }
            }
        }
    }

    private fun match(segment: Int, cell: Cell?, range: IntRange, query: String) =
        Match(segment, cell, range, whole = range.last - range.first + 1 == query.length)

    /** The body with every whole one of [found], which are in note order, replaced by [with]. */
    fun replace(segments: List<NoteSegments.Segment>, found: List<Match>, with: String): String {
        val line = with.replace('\r', ' ').replace('\n', ' ')
        val next = segments.toMutableList()
        for ((place, matches) in found.filter { it.whole }.groupBy { it.segment to it.cell }) {
            val (at, cell) = place
            val ranges = matches.map { it.range }
            val segment = next[at]
            if (segment is NoteSegments.Segment.Text) {
                next[at] = segment.copy(text = splice(segment.text, ranges, line))
            } else if (segment is NoteSegments.Segment.Table && cell != null) {
                val table = NoteTables.read(segment.text) ?: continue
                val raw = (listOf(table.header) + table.rows)[cell.row][cell.index].raw
                val source = NoteTables.setCell(segment.text, cell.row, cell.index, splice(raw, ranges, line))
                next[at] = segment.copy(text = source)
            }
        }
        return NoteSegments.join(next)
    }

    private fun splice(text: String, ranges: List<IntRange>, with: String): String = buildString {
        var from = 0
        for (range in ranges) {
            append(text, from, range.first).append(with)
            from = range.last + 1
        }
        append(text, from, text.length)
    }

    /** Where [query] reads in [source], which [spans] are of, ignoring case, from left to right without overlapping. */
    fun hits(
        source: String,
        query: String,
        spans: List<MarkdownHighlight.Span> = MarkdownHighlight.spans(source),
    ): List<IntRange> {
        if (query.isEmpty()) return emptyList()
        val hidden = BooleanArray(source.length)
        for (span in spans) {
            if (span.kind in HIDDEN) hidden.fill(true, span.start, span.end)
        }
        val offsets = source.indices.filterNot { hidden[it] }
        val shown = String(CharArray(offsets.size) { source[offsets[it]] })
        return buildList {
            var at = shown.indexOf(query, ignoreCase = true)
            while (at >= 0) {
                add(offsets[at]..offsets[at + query.length - 1])
                at = shown.indexOf(query, at + query.length, ignoreCase = true)
            }
        }
    }
}
