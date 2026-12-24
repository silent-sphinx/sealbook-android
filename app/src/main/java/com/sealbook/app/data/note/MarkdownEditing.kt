package com.sealbook.app.data.note

/**
 * The formatting toolbar's edits, on the markdown source and its selection.
 * Each one toggles: applied twice, it puts the text back as it was.
 */
object MarkdownEditing {

    data class Edit(val text: String, val start: Int, val end: Int)

    enum class LinePrefix(val marker: String) {
        BULLET("- "),
        NUMBERED("1. "),
        TASK("- [ ] "),
        QUOTE("> "),
    }

    private val LIST_PREFIX = Regex("^([ \t]*)(- \\[[ xX]\\] |[-*+] |\\d{1,9}[.)] |> )")
    private val HEADING_PREFIX = Regex("^(#{1,6}) ")

    /** Wraps the selection in [marker], or unwraps it when it is already wrapped. */
    fun wrap(edit: Edit, marker: String): Edit {
        val (text, start, end) = edit
        val n = marker.length
        if (start >= n && text.startsWith(marker, start - n) && text.startsWith(marker, end)) {
            val out = text.removeRange(end, end + n).removeRange(start - n, start)
            return Edit(out, start - n, end - n)
        }
        val selected = text.substring(start, end)
        if (selected.length >= 2 * n && selected.startsWith(marker) && selected.endsWith(marker)) {
            val inner = selected.substring(n, selected.length - n)
            return Edit(text.replaceRange(start, end, inner), start, start + inner.length)
        }
        val out = text.substring(0, start) + marker + selected + marker + text.substring(end)
        return Edit(out, start + n, end + n)
    }

    /**
     * Gives every selected line [prefix], replacing another list or quote
     * marker, or removes it when every line already has it.
     */
    fun linePrefix(edit: Edit, prefix: LinePrefix): Edit {
        val (from, to) = lineSpan(edit)
        val lines = edit.text.substring(from, to).split("\n")
        val all = lines.all { line -> LIST_PREFIX.find(line)?.groupValues?.get(2)?.let { same(it, prefix) } == true }
        var number = 1
        val changed = lines.map { line ->
            val match = LIST_PREFIX.find(line)
            val indent = match?.groupValues?.get(1) ?: line.takeWhile { it == ' ' || it == '\t' }
            val rest = line.substring(match?.range?.last?.plus(1) ?: indent.length)
            when {
                all -> indent + rest
                line.isBlank() && lines.size > 1 -> line
                prefix == LinePrefix.NUMBERED -> indent + "${number++}. " + rest
                else -> indent + prefix.marker + rest
            }
        }
        return replaceSpan(edit, from, to, changed.joinToString("\n"))
    }

    private fun same(found: String, prefix: LinePrefix): Boolean = when (prefix) {
        LinePrefix.TASK -> found.startsWith("- [")
        LinePrefix.BULLET -> found.length == 2 && found[0] in "-*+"
        LinePrefix.NUMBERED -> found.first().isDigit()
        LinePrefix.QUOTE -> found == "> "
    }

    /** Cycles the cursor's line through no heading, then levels 1 to 3. */
    fun heading(edit: Edit): Edit {
        val (from, to) = lineSpan(edit.copy(end = edit.start))
        val line = edit.text.substring(from, to)
        val level = HEADING_PREFIX.find(line)?.groupValues?.get(1)?.length ?: 0
        val rest = line.replaceFirst(HEADING_PREFIX, "")
        val next = if (level >= 3) rest else "#".repeat(level + 1) + " " + rest
        return replaceSpan(edit, from, to, next)
    }

    /** Gives the cursor's line a heading of exactly [level], replacing any it has. */
    fun setHeading(edit: Edit, level: Int): Edit {
        val (from, to) = lineSpan(edit.copy(end = edit.start))
        val rest = edit.text.substring(from, to).replaceFirst(HEADING_PREFIX, "")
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

    /** Fences the selected lines as a code block, or unfences a block the selection sits in. */
    fun codeBlock(edit: Edit): Edit {
        val (from, to) = lineSpan(edit)
        val body = edit.text.substring(from, to)
        val lines = body.split("\n")
        if (lines.size >= 2 && lines.first().startsWith("```") && lines.last().trim() == "```") {
            return replaceSpan(edit, from, to, lines.subList(1, lines.size - 1).joinToString("\n"))
        }
        val fenced = "```\n$body\n```"
        val out = edit.text.replaceRange(from, to, fenced)
        return Edit(out, from + 4, from + 4 + body.length)
    }

    /** The link the cursor or selection is inside, by its offsets, or null outside one. */
    private fun linkAround(edit: Edit): MarkdownHighlight.Span? =
        MarkdownHighlight.spans(edit.text).lastOrNull {
            it.kind == MarkdownHighlight.Kind.LINK &&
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

    /** A two-column table on lines of its own, with the first header cell selected. */
    fun table(edit: Edit): Edit = insertBlock(edit, NoteTables.TEMPLATE, 2, 8)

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
