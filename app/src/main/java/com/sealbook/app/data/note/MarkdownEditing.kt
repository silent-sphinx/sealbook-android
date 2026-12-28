package com.sealbook.app.data.note

import com.sealbook.app.data.note.MarkdownHighlight.Kind
import com.sealbook.app.data.note.MarkdownHighlight.Span

/**
 * The formatting toolbar's edits, on the markdown source and its selection.
 * Those that style lines toggle: applied again, the style comes off. The marks on
 * the words selected are [NoteMarks]'s.
 */
object MarkdownEditing {

    data class Edit(val text: String, val start: Int, val end: Int)

    enum class LinePrefix(val marker: String) {
        BULLET("- "),
        NUMBERED("1. "),
        TASK("- [ ] "),
        QUOTE("> "),
    }

    private val HEADING_PREFIX = Regex("^#{1,6}[ \t]+")

    private val LISTS = setOf(Kind.BULLET, Kind.ORDERED, Kind.TASK_LEAD)
    private val LINES = LISTS +
        setOf(Kind.HEADING1, Kind.HEADING2, Kind.HEADING3, Kind.HEADING4, Kind.QUOTE, Kind.CODE_BLOCK, Kind.CODE_FENCE)

    /**
     * What the toolbar lights up: the [line] style where the selection starts, null
     * for ordinary text, the [marks] all of the words selected have, and whether it
     * is in a link that can be changed.
     */
    data class Formats(val line: Kind?, val marks: Set<NoteMarks.Mark>, val link: Boolean) {
        val inList get() = line in LISTS
    }

    /** [spans] are those of the edit's text. */
    fun formatsAt(edit: Edit, spans: List<Span> = MarkdownHighlight.spans(edit.text)): Formats {
        val (from, to) = lineSpan(edit.copy(end = edit.start))
        val line = spans.firstOrNull { it.start >= from && it.end <= to && it.kind in LINES }?.kind
        return Formats(
            line = if (line == Kind.CODE_FENCE) Kind.CODE_BLOCK else line,
            marks = NoteMarks.on(edit, spans),
            link = linkAround(edit, spans)?.let { edit.text[it.start] == '[' } == true,
        )
    }

    /** [line] without the marker that styles it. */
    private fun bare(line: String): String = line.drop(NoteTyping.markerLength(line)).replaceFirst(HEADING_PREFIX, "")

    /** Makes the cursor's line ordinary text, or the whole code block it is in. */
    fun plain(edit: Edit): Edit {
        if (codeAround(edit) != null) return codeBlock(edit)
        val (from, to) = lineSpan(edit.copy(end = edit.start))
        return replaceSpan(edit, from, to, bare(edit.text.substring(from, to)))
    }

    /**
     * Gives every selected line [prefix], replacing any other marker it has, or
     * removes it when every line already has it.
     */
    fun linePrefix(edit: Edit, prefix: LinePrefix): Edit {
        val (from, to) = lineSpan(edit)
        val lines = edit.text.substring(from, to).split("\n")
        val all = lines.all { styleOf(it) == prefix }
        var number = 1
        val changed = lines.map { line ->
            val indent = line.takeWhile { it == ' ' || it == '\t' }
            val rest = bare(line.substring(indent.length))
            when {
                all -> indent + rest
                line.isBlank() && lines.size > 1 -> line
                prefix == LinePrefix.NUMBERED -> indent + "${number++}. " + rest
                else -> indent + prefix.marker + rest
            }
        }
        return replaceSpan(edit, from, to, changed.joinToString("\n"))
    }

    private fun styleOf(line: String): LinePrefix? {
        val marker = line.take(NoteTyping.markerLength(line)).trimStart()
        return when {
            marker.isEmpty() || marker[0] == '#' -> null
            marker[0] == '>' -> LinePrefix.QUOTE
            '[' in marker -> LinePrefix.TASK
            marker[0].isDigit() -> LinePrefix.NUMBERED
            else -> LinePrefix.BULLET
        }
    }

    /** Gives the cursor's line a heading of exactly [level], replacing any other marker it has. */
    fun setHeading(edit: Edit, level: Int): Edit {
        val (from, to) = lineSpan(edit.copy(end = edit.start))
        val rest = bare(edit.text.substring(from, to))
        return replaceSpan(edit, from, to, "#".repeat(level.coerceIn(1, 3)) + " " + rest)
    }

    /** A thematic break on its own line, with the cursor on the empty line after it. */
    fun rule(edit: Edit): Edit = insertBlock(edit, "---\n", 4, 4)

    private val SLASH_COMMAND = Regex("^/([A-Za-z0-9 ]{0,20})$")

    /**
     * The text typed after a `/` that opens an otherwise empty line, when the
     * cursor sits at the end of it; null anywhere else, so a slash in the middle
     * of a sentence or a path never opens the block menu.
     */
    fun slashQuery(text: String, cursor: Int): String? {
        if (cursor !in 0..text.length) return null
        val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
        val lineEnd = text.indexOf('\n', cursor).let { if (it == -1) text.length else it }
        if (lineEnd != cursor) return null
        return SLASH_COMMAND.find(text.substring(lineStart, cursor))?.groupValues?.get(1)
    }

    /** Removes the `/query` the cursor's line holds, leaving the cursor on the emptied line. */
    fun removeSlashCommand(edit: Edit): Edit {
        val lineStart = edit.text.lastIndexOf('\n', edit.start - 1) + 1
        return Edit(edit.text.removeRange(lineStart, edit.start), lineStart, lineStart)
    }

    /** Fences the selected lines as a code block, or unfences the one the selection is in. */
    fun codeBlock(edit: Edit): Edit {
        codeAround(edit)?.let { (open, close) ->
            val from = (open.end + 1).coerceAtMost(edit.text.length)
            val to = if (close == null) edit.text.length else (close.start - 1).coerceAtLeast(from)
            val code = edit.text.substring(from, to)
            fun carried(offset: Int) = open.start + (offset - from).coerceIn(0, code.length)
            val text = edit.text.replaceRange(open.start, close?.end ?: edit.text.length, code)
            return Edit(text, carried(edit.start), carried(edit.end))
        }
        val (from, to) = lineSpan(edit)
        val lines = edit.text.substring(from, to)
        val body = if (edit.start == edit.end) bare(lines) else lines
        val text = edit.text.replaceRange(from, to, "```\n$body\n```")
        val bodyFrom = from + 4
        if (edit.start != edit.end) return Edit(text, bodyFrom, bodyFrom + body.length)
        val cursor = bodyFrom + (body.length - (to - edit.start)).coerceAtLeast(0)
        return Edit(text, cursor, cursor)
    }

    /** The fences of the code block the selection is in. One left open has no second, and runs to the end. */
    private fun codeAround(edit: Edit): Pair<Span, Span?>? =
        MarkdownHighlight.spans(edit.text).filter { it.kind == Kind.CODE_FENCE }.chunked(2)
            .map { it[0] to it.getOrNull(1) }
            .firstOrNull { (open, close) -> edit.start >= open.start && edit.end <= (close?.end ?: edit.text.length) }

    /** The link the cursor or selection is inside, by its offsets, or null outside one. */
    private fun linkAround(edit: Edit, spans: List<Span> = MarkdownHighlight.spans(edit.text)): Span? =
        spans.lastOrNull {
            it.kind == Kind.LINK &&
                if (edit.start == edit.end) edit.start > it.start && edit.start < it.end else edit.start >= it.start && edit.end <= it.end
        }

    /** Where the `[label](target)` around the cursor goes, or null when there is none to change. */
    fun linkTarget(edit: Edit): String? =
        linkAround(edit)?.takeIf { edit.text[it.start] == '[' }?.let { NoteLinks.hrefAt(edit.text, it.start) }

    /**
     * Links the selection to [href], or changes the link the cursor is in. With
     * nothing selected the link is named [title]. A null [href] takes the link
     * off and leaves its words.
     */
    fun setLink(edit: Edit, href: String?, title: String = ""): Edit {
        val around = linkAround(edit)
        val selected = edit.text.substring(edit.start, edit.end)
        val (from, to, label) = when {
            around != null -> {
                val source = edit.text.substring(around.start, around.end)
                val words = if (source.startsWith("[")) source.substring(1, source.indexOf(']')) else source
                Triple(around.start, around.end, words)
            }
            // A link cannot run over a line's end.
            selected.isNotBlank() && '\n' !in selected -> Triple(edit.start, edit.end, linkLabel(selected))
            else -> Triple(edit.end, edit.end, linkLabel(title))
        }
        if (href == null && around == null) return edit
        val link = if (href == null) label else "[$label]($href)"
        return Edit(edit.text.replaceRange(from, to, link), from + link.length, from + link.length)
    }

    /** Without what would end the label early. */
    private fun linkLabel(text: String) = text.replace(Regex("[\\[\\]\\\\]"), "").replace('\n', ' ')

    /** A two-column table on lines of its own. */
    fun table(edit: Edit): Edit = insertBlock(edit, NoteTables.TEMPLATE, 2, 2)

    /** A photo reference on a line of its own, after the cursor. */
    fun photo(edit: Edit, alt: String, attachmentId: String): Edit {
        val safeAlt = alt.replace(Regex("[\\[\\]\n]"), " ").trim()
        val block = "![$safeAlt](${Markdown.ATTACHMENT_SCHEME}$attachmentId)"
        val at = insertBlock(edit.copy(start = edit.end), block, 0, 0)
        return at.copy(start = at.end + block.length, end = at.end + block.length)
    }

    /** Inserts [block] as its own paragraph, selecting [selFrom] to [selTo] inside it. */
    private fun insertBlock(edit: Edit, block: String, selFrom: Int, selTo: Int): Edit {
        val text = edit.text
        val before = text.substring(0, edit.start)
        val after = text.substring(edit.end)
        val lead = when {
            before.isEmpty() || before.endsWith("\n\n") -> ""
            before.endsWith("\n") -> "\n"
            else -> "\n\n"
        }
        val trail = when {
            after.isEmpty() || after.startsWith("\n\n") -> ""
            after.startsWith("\n") -> "\n"
            else -> "\n\n"
        }
        val offset = before.length + lead.length
        return Edit(before + lead + block + trail + after, offset + selFrom, offset + selTo)
    }

    /** From the start of the first selected line to the end of the last. */
    private fun lineSpan(edit: Edit): Pair<Int, Int> {
        val text = edit.text
        val from = text.lastIndexOf('\n', (edit.start - 1).coerceAtLeast(-1)).let { if (edit.start == 0) 0 else it + 1 }
        val endAt = if (edit.end > edit.start && text.getOrNull(edit.end - 1) == '\n') edit.end - 1 else edit.end
        val to = text.indexOf('\n', endAt).let { if (it == -1) text.length else it }
        return from to to
    }

    private fun replaceSpan(edit: Edit, from: Int, to: Int, replacement: String): Edit {
        val out = edit.text.replaceRange(from, to, replacement)
        val delta = replacement.length - (to - from)
        val start = if (edit.start == edit.end) (edit.start + delta).coerceIn(from, from + replacement.length) else from
        val end = if (edit.start == edit.end) start else from + replacement.length
        return Edit(out, start, end)
    }
}
