package com.sealbook.app.data.note

/**
 * A note body as the editor lays it out: runs of text, with each pipe table
 * lifted out to be drawn and edited as a grid.
 *
 * Tables are found with [Markdown.parse] rather than a second grammar, so the
 * editor, the preview and the web agree on what is a table. The segments tile
 * the body exactly: [join] of [split] is the original string.
 */
object NoteSegments {

    sealed interface Segment {
        /**
         * A run of lines. A [virtual] one holds no line of the body: it is the
         * empty place before a table that opens the note, or after one that ends
         * it, where the cursor can go.
         */
        data class Text(val text: String, val virtual: Boolean = false) : Segment

        /** A table's source lines, including the layout comment when it has one. */
        data class Table(val text: String) : Segment
    }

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
        // that has any stays whole rather than misplace a table.
        if ('\r' in body || !mayHaveTable(body)) return listOf(Segment.Text(body))
        val ranges = Markdown.parse(body)
            .filterIsInstance<Markdown.Block.Table>()
            .mapNotNull { table -> table.from?.let { from -> table.to?.let { to -> from to to } } }
        if (ranges.isEmpty()) return listOf(Segment.Text(body))

        val lines = body.split("\n")
        val out = mutableListOf<Segment>()
        var at = 0
        for ((from, to) in ranges) {
            when {
                from > at -> out += Segment.Text(lines.subList(at, from).joinToString("\n"))
                at == 0 -> out += Segment.Text("", virtual = true)
            }
            out += Segment.Table(lines.subList(from, to.coerceAtMost(lines.size)).joinToString("\n"))
            at = to
        }
        out += if (at < lines.size) {
            Segment.Text(lines.subList(at, lines.size).joinToString("\n"))
        } else {
            Segment.Text("", virtual = true)
        }
        return out
    }

    fun join(segments: List<Segment>): String =
        segments.filterNot { it is Segment.Text && it.virtual }
            .joinToString("\n") { if (it is Segment.Text) it.text else (it as Segment.Table).text }

    /** Source lines before segment [index], so a line inside it can be addressed in the body. */
    fun lineOffset(segments: List<Segment>, index: Int): Int =
        segments.take(index).sumOf { segment ->
            when {
                segment is Segment.Text && segment.virtual -> 0
                segment is Segment.Text -> segment.text.count { it == '\n' } + 1
                else -> (segment as Segment.Table).text.count { it == '\n' } + 1
            }
        }

    /**
     * Puts [newText] in the text segment at [index].
     *
     * A virtual segment becomes real the moment it holds text, and takes a blank
     * line to keep the table from reading as part of the paragraph beside it: a
     * table does not interrupt a paragraph, and a row can follow one.
     */
    fun replaceText(segments: List<Segment>, index: Int, newText: String): Replacement {
        val current = segments[index] as Segment.Text
        if (current.virtual && newText.isEmpty()) return Replacement(join(segments), "", 0)
        val (text, shift) = when {
            !current.virtual -> newText to 0
            index == 0 -> "$newText\n" to 0
            else -> "\n$newText" to 1
        }
        val next = segments.toMutableList().also { it[index] = Segment.Text(text) }
        return Replacement(join(next), text, shift)
    }

    /** The body without the table at [index]; the text either side keeps its own blank lines. */
    fun removeTable(segments: List<Segment>, index: Int): String =
        join(segments.filterIndexed { i, _ -> i != index })

    fun replaceTable(segments: List<Segment>, index: Int, newSource: String): String {
        val next = segments.toMutableList().also { it[index] = Segment.Table(newSource) }
        return join(next)
    }
}
