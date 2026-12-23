package com.sealbook.app.data.note

import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.NoteDraft
import uniffi.sealbook_core.MergeOutcome
import uniffi.sealbook_core.mergePayload

/** Decides what an open note's draft has to save, and brings another device's change into it. */
object NoteEditSession {

    /**
     * What the draft becomes once the stored note is taken in. [conflictCopy] is
     * the payload of a second note to write when both sides changed the same
     * text: the stored version stays and this device's is kept beside it, the
     * same rule core follows when it sends a queued write.
     */
    data class Rebased(val draft: NoteDraft, val conflictCopy: String? = null)

    /**
     * Whether [draft] differs from [saved], the draft as last opened or written.
     * [saved] is null for a new note, which is worth writing once it holds text.
     */
    fun needsSaving(draft: NoteDraft, saved: NoteDraft?): Boolean =
        if (saved == null) {
            draft.title.isNotBlank() || draft.body.isNotBlank()
        } else {
            draft.content() != saved.content()
        }

    private fun NoteDraft.content() = copy(createdAt = null, updatedAt = null, raw = null)

    /** Merges [stored] into [draft], whose `raw` is the payload both were made from. */
    fun rebase(draft: NoteDraft, stored: Note, date: String): Rebased {
        val local = NoteSerialization.serializeNote(draft)
        val (payload, copy) = when (val merged = mergePayload(NOTE_CONTENT_TYPE, draft.raw, local, stored.raw, date)) {
            is MergeOutcome.Same -> stored.raw to null
            is MergeOutcome.Merged -> merged.payload to null
            is MergeOutcome.Conflict -> (merged.payload ?: stored.raw) to merged.copy
        }
        val next = NoteSerialization.parseNote(stored.id, payload).toDraft().copy(raw = stored.raw)
        // The payload holds the title trimmed, which would eat a space just typed.
        val typedTitle = NoteSerialization.parseNote(stored.id, local).title == next.title
        return Rebased(if (typedTitle) next.copy(title = draft.title) else next, copy)
    }

    /** Where a cursor at [offset] of [old] belongs in [new], so text changed above it does not move it. */
    fun carryOffset(old: String, new: String, offset: Int): Int {
        val at = offset.coerceIn(0, old.length)
        val shared = minOf(old.length, new.length)
        var prefix = 0
        while (prefix < shared && old[prefix] == new[prefix]) prefix += 1
        if (at <= prefix) return at
        var suffix = 0
        while (suffix < shared - prefix && old[old.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix += 1
        return if (at >= old.length - suffix) at + new.length - old.length else prefix
    }
}
