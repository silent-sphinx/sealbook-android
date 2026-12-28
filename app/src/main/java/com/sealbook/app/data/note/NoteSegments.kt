package com.sealbook.app.data.note

/**
 * A note body as the editor lays it out: runs of text, with each pipe table
 * lifted out to be drawn and edited as a grid, and each photo on a line of its
 * own lifted out to be shown.
 *
 * Both are found by [Markdown] rather than a second grammar, so the editor, the
 * preview and the web agree on what they are. The segments tile the body
 * exactly: [join] of [split] is the original string.
 */
object NoteSegments {

    sealed interface Segment {
        /** The segment's source lines. */
        val text: String

        /**
         * A run of lines. A [virtual] one holds no line of the body: it is the
         * empty place before a table or photo that opens the note, or after one
         * that ends it, where the cursor can go.
         */
        data class Text(override val text: String, val virtual: Boolean = false) : Segment

        /** A table's source lines, including the layout comment when it has one. */
        data class Table(override val text: String) : Segment

        /** The line that shows the note's attachment [id]. */
        data class Photo(override val text: String, val id: String, val alt: String) : Segment
    }

    /** The lines [from] until [to] that [make] turns into one segment. */
    private class Lifted(val from: Int, val to: Int, val make: (String) -> Segment)

    /** The segments of [body] after one is changed, and where the caret moves. */
    data class Replacement(val body: String, val text: String, val caretShift: Int)

    /**
     * Whether any line could be a table's delimiter row. A cheap scan that keeps
     * the full parse off the keystroke path for the notes that have no table.
     */
    private fun mayHaveTable(body: String): Boolean {
        var lineStart = 0
        while (lineStart <= body.length) {
            val end = body.indexOf('\n', lineStart).let { if (it == -1) body.length else it }
            var dash = false
            var pipe = false
            var other = false
            for (i in lineStart until end) {
                when (body[i]) {
                    '-' -> dash = true
                    '|' -> pipe = true
                    ':', ' ', '\t' -> Unit
                    else -> {
                        other = true
                        break
                    }
                }
            }
            if (dash && pipe && !other) return true
            if (end == body.length) break
            lineStart = end + 1
        }
        return false
    }

    fun split(body: String): List<Segment> {
        // The parser reads a bare CR as a line break and this does not, so a body
        // that has any stays whole rather than misplace a table or photo.
        if ('\r' in body) return listOf(Segment.Text(body))
        val tables = tablesIn(body)
        val lifted = (tables + photosIn(body).filter { photo -> tables.none { photo.from in it.from until it.to } })
            .sortedBy { it.from }
        if (lifted.isEmpty()) return listOf(Segment.Text(body))

        val lines = body.split("\n")
        val out = mutableListOf<Segment>()
        var at = 0
        for (block in lifted) {
            when {
                block.from > at -> out += Segment.Text(lines.subList(at, block.from).joinToString("\n"))
                at == 0 -> out += Segment.Text("", virtual = true)
            }
            out += block.make(lines.subList(block.from, block.to.coerceAtMost(lines.size)).joinToString("\n"))
            at = block.to
        }
        out += if (at < lines.size) {
            Segment.Text(lines.subList(at, lines.size).joinToString("\n"))
        } else {
            Segment.Text("", virtual = true)
        }
        return out
    }

    private fun tablesIn(body: String): List<Lifted> {
        if (!mayHaveTable(body)) return emptyList()
        return Markdown.parse(body)
            .filterIsInstance<Markdown.Block.Table>()
            .mapNotNull { table -> table.from?.let { from -> table.to?.let { to -> Lifted(from, to, Segment::Table) } } }
    }

    private fun photosIn(body: String): List<Lifted> {
        if (Markdown.ATTACHMENT_SCHEME !in body) return emptyList()
        return Markdown.photoLines(body)
            .map { (line, photo) -> Lifted(line, line + 1) { Segment.Photo(it, photo.attachmentId, photo.alt) } }
    }

    fun join(segments: List<Segment>): String =
        segments.filterNot { it is Segment.Text && it.virtual }.joinToString("\n") { it.text }

    /** Source lines before segment [index], so a line inside it can be addressed in the body. */
    fun lineOffset(segments: List<Segment>, index: Int): Int =
        segments.take(index).sumOf { segment ->
            if (segment is Segment.Text && segment.virtual) 0 else segment.text.count { it == '\n' } + 1
        }

    /** The segment that holds [offset] of the body, and the offset inside it. */
    fun locate(segments: List<Segment>, offset: Int): Pair<Int, Int> {
        var start = 0
        var last = 0 to 0
        segments.forEachIndexed { index, segment ->
            if (segment is Segment.Text && segment.virtual) return@forEachIndexed
            val within = offset - start
            last = index to within.coerceIn(0, segment.text.length)
            if (within <= segment.text.length) return last
            start += segment.text.length + 1
        }
        return last
    }

    /**
     * Puts [newText] in the text segment at [index].
     *
     * A virtual segment becomes real the moment it holds text, and takes a blank
     * line to keep the table from reading as part of the paragraph beside it: a
     * table does not interrupt a paragraph, and a row can follow one. So does text
     * on the blank line that did that until now, such as the only one between two.
     */
    fun replaceText(segments: List<Segment>, index: Int, newText: String): Replacement {
        val current = segments[index] as Segment.Text
        if (current.virtual && newText.isEmpty()) return Replacement(join(segments), "", 0)
        fun fills(line: (String) -> String) = current.virtual || line(current.text).isBlank() && line(newText).isNotBlank()
        val above = index > 0 && fills { it.substringBefore('\n') }
        val below = index < segments.lastIndex && fills { it.substringAfterLast('\n') }
        val text = (if (above) "\n" else "") + newText + (if (below) "\n" else "")
        val next = segments.toMutableList().also { it[index] = Segment.Text(text) }
        return Replacement(join(next), text, if (above) 1 else 0)
    }

    /** The body without the table or photo at [index]; the text either side keeps its own blank lines. */
    fun remove(segments: List<Segment>, index: Int): String =
        join(segments.filterIndexed { i, _ -> i != index })

    fun replaceTable(segments: List<Segment>, index: Int, newSource: String): String {
        val next = segments.toMutableList().also { it[index] = Segment.Table(newSource) }
        return join(next)
    }
}
