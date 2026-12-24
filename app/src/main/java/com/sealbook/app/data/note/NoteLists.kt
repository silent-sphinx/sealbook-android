package com.sealbook.app.data.note

import com.sealbook.app.data.note.MarkdownEditing.Edit
import com.sealbook.app.data.note.MarkdownHighlight.Kind

/** Moves list items a level in or out, with what is nested under them, as desktop's Tab does. */
object NoteLists {

    /** Deeper than [Markdown] nests a list, an item would read as one of the level above. */
    private const val MAX_ANCESTORS = 5

    private val NOT_ITEMS = setOf(Kind.CODE_BLOCK, Kind.CODE_FENCE, Kind.RULE)

    /** A list item's line, with its [indent] in columns and the [rest] from its task box or text on. */
    private data class Item(val indent: Int, val marker: String, val space: String, val rest: String) {
        val number = marker.dropLast(1).toLongOrNull()
        val line get() = " ".repeat(indent) + marker + space + rest
    }

    private fun parse(line: String): Item? {
        val (indent, bullet, number, dot, space) = NoteTyping.LIST.find(line)?.destructured ?: return null
        val marker = bullet + number + dot
        return Item(Markdown.columnWidth(indent), marker, space, line.substring(indent.length + marker.length + space.length))
    }

    /** Whether the selection starts in a list item. */
    fun inItem(edit: Edit): Boolean {
        val from = edit.text.lastIndexOf('\n', edit.start - 1) + 1
        val to = edit.text.indexOf('\n', edit.start).let { if (it == -1) edit.text.length else it }
        if (parse(edit.text.substring(from, to)) == null) return false
        return MarkdownHighlight.spans(edit.text).none { it.start == from && it.kind in NOT_ITEMS }
    }

    /** Moves each selected item one level. One that cannot go there stays, so the edit may change nothing. */
    fun move(edit: Edit, deeper: Boolean): Edit {
        val lines = edit.text.split("\n")
        val apart = MarkdownHighlight.spans(edit.text).filter { it.kind in NOT_ITEMS }.mapTo(HashSet()) { it.start }
        val starts = lines.runningFold(0) { at, line -> at + line.length + 1 }
        val items = lines.mapIndexedTo(mutableListOf()) { i, line -> if (starts[i] in apart) null else parse(line) }
        val list = Lines(lines, items)

        val first = edit.text.substring(0, edit.start).count { it == '\n' }
        val last = edit.text.substring(0, edit.end).count { it == '\n' }
        var at = first
        while (at <= last) {
            // Read before the move, after which the next item can be under this one.
            val end = if (items[at] == null) at + 1 else list.groupEnd(at)
            at = if (list.move(at, deeper)) end else at + 1
        }
        if (list.moved.isEmpty()) return edit

        val out = lines.mapIndexed { i, line -> if (i in list.moved) items[i]!!.line else line }
        val outStarts = out.runningFold(0) { sum, line -> sum + line.length + 1 }
        // Only what is ahead of an item's text changes, so an offset is kept by its distance from the line's end.
        fun carried(offset: Int, line: Int): Int =
            outStarts[line] + (out[line].length - (starts[line] + lines[line].length - offset)).coerceAtLeast(0)
        return Edit(out.joinToString("\n"), carried(edit.start, first), carried(edit.end, last))
    }

    private class Lines(private val source: List<String>, private val items: MutableList<Item?>) {
        /** The lines rewritten so far. */
        val moved = mutableSetOf<Int>()

        private fun put(at: Int, item: Item) {
            if (items[at] == item) return
            items[at] = item
            moved += at
        }

        /** The items from [at] by [step] for as long as the list goes on, over single blank lines. */
        private fun run(at: Int, step: Int): Sequence<IndexedValue<Item>> = sequence {
            var i = at + step
            while (i in items.indices) {
                if (items[i] == null && source[i].isBlank()) i += step
                yield(IndexedValue(i, items.getOrNull(i) ?: break))
                i += step
            }
        }

        /** One past [at] and everything nested under it. */
        fun groupEnd(at: Int): Int {
            val own = items[at]!!.indent
            return (run(at, 1).takeWhile { it.value.indent > own }.lastOrNull()?.index ?: at) + 1
        }

        fun move(at: Int, deeper: Boolean): Boolean {
            val item = items[at] ?: return false
            val above = run(at, -1)
            val target = if (deeper) {
                val parent = above.firstOrNull { it.value.indent <= item.indent }?.value
                if (parent == null || parent.indent < item.indent || ancestors(at) >= MAX_ANCESTORS) return false
                above.takeWhile { it.value.indent > item.indent }.minOfOrNull { it.value.indent }
                    ?: (parent.indent + parent.marker.length + 1)
            } else {
                if (item.indent == 0) return false
                above.firstOrNull { it.value.indent < item.indent }?.value?.indent ?: 0
            }
            // On another level, it takes up the list that is there.
            val sibling = above.takeWhile { it.value.indent >= target }.firstOrNull { it.value.indent == target }?.value
            val marker = when {
                sibling == null -> if (item.number == null) item.marker else "1${item.marker.last()}"
                sibling.number == null -> sibling.marker
                else -> "${sibling.number + 1}${sibling.marker.last()}"
            }

            val nested = (at + 1 until groupEnd(at)).filter { items[it] != null }
            val text = target + marker.length + 1
            val shift = (target + marker.length - item.indent - item.marker.length)
                .coerceAtLeast(text - (nested.minOfOrNull { items[it]!!.indent } ?: text))
            put(at, item.copy(indent = target, marker = marker))
            for (i in nested) put(i, items[i]!!.run { copy(indent = indent + shift) })

            if (deeper) {
                renumber(at, item.indent, item.number)
            } else {
                // The items that followed it are under it now, counted afresh when none were before.
                val under = run(at, 1).firstOrNull()?.value
                if (under != null && under.indent > target) {
                    renumber(at, under.indent, if (nested.isEmpty()) 1 else under.number)
                }
            }
            renumber(at, target, items[at]!!.number?.plus(1))
            return true
        }

        private fun ancestors(at: Int): Int {
            var indent = items[at]!!.indent
            return run(at, -1).count { (_, item) -> (item.indent < indent).also { if (it) indent = item.indent } }
        }

        /** Counts the numbered items after [at] that sit at [indent] on from [first]. */
        private fun renumber(at: Int, indent: Int, first: Long?) {
            var number = first ?: return
            for ((i, item) in run(at, 1).takeWhile { it.value.indent >= indent }) {
                if (item.indent > indent) continue
                if (item.number == null) return
                put(i, item.copy(marker = "${number++}${item.marker.last()}"))
            }
        }
    }
}
