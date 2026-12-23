package com.sealbook.app.data.note

import com.sealbook.app.data.note.MarkdownHighlight.Kind

/** Finds text in an open note as it reads, so not in syntax the editor hides, such as a link's address. */
object NoteFind {

    /** A table cell, by its row and its place among that row's cells. */
    data class Cell(val row: Int, val index: Int)

    /** A match over [range] of a segment's text, or of the raw text of its [cell]. */
    data class Match(val segment: Int, val cell: Cell?, val range: IntRange)

    private val HIDDEN = setOf(Kind.MARKER, Kind.TASK_BOX, Kind.TASK_DONE, Kind.TASK_LEAD, Kind.BULLET, Kind.RULE)

    fun matches(segments: List<NoteSegments.Segment>, query: String): List<Match> {
        if (query.isEmpty()) return emptyList()
        return segments.flatMapIndexed { at, segment ->
            when (segment) {
                is NoteSegments.Segment.Text -> hits(segment.text, query).map { Match(at, null, it) }
                is NoteSegments.Segment.Table -> inTable(at, segment.text, query)
                is NoteSegments.Segment.Photo -> emptyList()
            }
        }
    }

    private fun inTable(at: Int, source: String, query: String): List<Match> {
        val table = NoteTables.read(source) ?: return emptyList()
        return (listOf(table.header) + table.rows).flatMapIndexed { row, cells ->
            cells.flatMapIndexed { index, cell -> hits(cell.raw, query).map { Match(at, Cell(row, index), it) } }
        }
    }

    /** Where [query] reads in [source], ignoring case, from left to right without overlapping. */
    fun hits(source: String, query: String): List<IntRange> {
        if (query.isEmpty()) return emptyList()
        val hidden = BooleanArray(source.length)
        for (span in MarkdownHighlight.spans(source)) {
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
