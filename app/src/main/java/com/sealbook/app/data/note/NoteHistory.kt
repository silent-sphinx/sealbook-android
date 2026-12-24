package com.sealbook.app.data.note

import com.sealbook.app.data.model.NoteDraft

/**
 * Undo and redo for the open note, as copies of it. A run of typing in one
 * place is one step until it pauses, as on desktop.
 */
class NoteHistory {

    private enum class Field { TITLE, BODY }

    /** Where the last keystroke left off, for the next to carry on from. */
    private data class Typing(val field: Field, val at: Int, val time: Long)

    private val undo = ArrayDeque<NoteDraft>()
    private val redo = ArrayDeque<NoteDraft>()
    private var typing: Typing? = null

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()

    fun clear() {
        undo.clear()
        redo.clear()
        typing = null
    }

    /** Takes in an edit made at [now], in milliseconds. One that changes nothing on the page is no step. */
    fun record(before: NoteDraft, after: NoteDraft, now: Long) {
        val title = before.title != after.title
        val body = before.body != after.body
        if (!title && !body && widths(before) == widths(after)) return
        val field = when {
            title && !body -> Field.TITLE
            body && !title -> Field.BODY
            else -> null
        }
        val change = when (field) {
            Field.TITLE -> TextChange.between(before.title, after.title)
            Field.BODY -> TextChange.between(before.body, after.body)
            null -> null
        }
        val last = typing
        val continues = last != null && change != null && last.field == field &&
            now - last.time < TYPING_PAUSE_MS &&
            last.at in change.start - 1..change.oldEnd + 1
        redo.clear()
        if (!continues) push(before)
        typing = if (field != null && change != null) Typing(field, change.newEnd, now) else null
    }

    fun undo(current: NoteDraft): NoteDraft? = step(undo, redo, current)

    fun redo(current: NoteDraft): NoteDraft? = step(redo, undo, current)

    private fun step(from: ArrayDeque<NoteDraft>, to: ArrayDeque<NoteDraft>, current: NoteDraft): NoteDraft? {
        val target = from.removeLastOrNull() ?: return null
        to.addLast(current)
        typing = null
        return current.copy(
            title = target.title,
            body = target.body,
            // A photo uploaded since stays listed, so that redo can show it again.
            attachments = (target.attachments + current.attachments).distinctBy { it.id },
        )
    }

    private fun push(before: NoteDraft) {
        undo.addLast(before)
        var held = undo.sumOf { it.body.length }
        while (undo.size > 1 && (undo.size > MAX_STEPS || held > MAX_CHARS)) held -= undo.removeFirst().body.length
    }

    private fun widths(draft: NoteDraft) =
        draft.attachments.mapNotNull { photo -> photo.displayWidth?.let { photo.id to it } }.toMap()

    private companion object {
        const val TYPING_PAUSE_MS = 1_000L
        const val MAX_STEPS = 200

        /** A note can be megabytes, and every step holds one. */
        const val MAX_CHARS = 8_000_000
    }
}
