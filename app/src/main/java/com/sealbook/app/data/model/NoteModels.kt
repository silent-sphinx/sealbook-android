package com.sealbook.app.data.model

import uniffi.sealbook_core.CoreNoteAttachment

/**
 * One note as it is drafted, before it has an object id.
 *
 * [raw] is the payload this draft was parsed from, when it came from one. A save
 * merges onto it, so a field written by a newer build survives an edit here
 * rather than being dropped.
 */
data class NoteDraft(
    val title: String = "",
    /** Markdown source, as typed. Rendered by `parseMarkdown`, never as HTML. */
    val body: String = "",
    val notebookId: String = DEFAULT_NOTEBOOK_ID,
    /**
     * The note this one sits under, making the notebook a tree rather than a
     * flat list. Absent for a note at the notebook's top level. A parent in
     * another notebook, or one that is missing, is read as absent rather than
     * followed.
     */
    val parentId: String? = null,
    val pinned: Boolean = false,
    /**
     * Photo references, as core read them. Nothing in this app can open an
     * attachment yet — its transport carries text bodies only — so they ride
     * through a save unread rather than being rebuilt from a view of them, which
     * is what stops an edit here dropping every photo in the note.
     */
    val attachments: List<CoreNoteAttachment> = emptyList(),
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val raw: String? = null,
)

data class Note(
    val id: String,
    val title: String,
    val body: String = "",
    val notebookId: String = DEFAULT_NOTEBOOK_ID,
    val parentId: String? = null,
    val pinned: Boolean = false,
    /** As [NoteDraft.attachments]: carried, not read. */
    val attachments: List<CoreNoteAttachment> = emptyList(),
    val createdAt: String? = null,
    val updatedAt: String? = null,
    /**
     * Whether this build reads the payload schema major the note declares. False
     * means it was still parsed, because a lenient read beats a blank row, but a
     * field this build understands may have changed meaning and a save will be
     * refused.
     */
    val readable: Boolean = true,
    val raw: String = "",
) {
    fun toDraft(): NoteDraft = NoteDraft(
        title = title,
        body = body,
        notebookId = notebookId,
        parentId = parentId,
        pinned = pinned,
        attachments = attachments,
        createdAt = createdAt,
        updatedAt = updatedAt,
        raw = raw,
    )
}

data class Notebook(
    val id: String,
    val name: String,
    /** Explicit colour; null means one derived from the id. */
    val color: String? = null,
    /** As [Note.readable]. */
    val readable: Boolean = true,
    val raw: String = "",
)

const val NOTE_CONTENT_TYPE = "application/sealbook.note+json"
const val NOTEBOOK_CONTENT_TYPE = "application/sealbook.notebook+json"

/**
 * The notebook every account has, reserved under a fixed id by
 * `sealbook-protocol` so each client recognises the one the others created.
 */
const val DEFAULT_NOTEBOOK_ID = "00000000-0000-0000-0000-000000000002"
const val DEFAULT_NOTEBOOK_NAME = "Default Notebook"

/** No notebook filter at all, as opposed to any particular notebook's id. */
const val ALL_NOTEBOOKS = "all"
const val UNTITLED_NOTE_TITLE = "Untitled note"
const val UNTITLED_NOTEBOOK_NAME = "Untitled"
