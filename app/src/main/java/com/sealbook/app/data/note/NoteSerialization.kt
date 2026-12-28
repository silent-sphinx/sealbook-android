package com.sealbook.app.data.note

import com.sealbook.app.data.drive.DriveOrder
import com.sealbook.app.data.model.*
import com.sealbook.app.data.orderedByRecency
import com.sealbook.app.data.orderedContainers
import org.json.JSONObject
import uniffi.sealbook_core.CoreNote
import uniffi.sealbook_core.CoreNoteDraft
import uniffi.sealbook_core.CoreNotebook
import uniffi.sealbook_core.noteParse
import uniffi.sealbook_core.noteWrite
import uniffi.sealbook_core.notebookNameById as coreNotebookNameById
import uniffi.sealbook_core.notebookParse
import uniffi.sealbook_core.notebookTone as coreNotebookTone
import uniffi.sealbook_core.notebookWrite
import uniffi.sealbook_core.resolveNotebookId as coreResolveNotebookId
import java.time.Instant
import java.time.OffsetDateTime

/**
 * The wire form of a note and a notebook.
 *
 * This is the plaintext inside the sealed envelope, shared with every other
 * client, and the one layer with no server check behind it: objects are sealed
 * before they leave, so a key this writes that the others do not read is caught
 * by the shared fixture or by nothing. Both the writer and the reader are
 * `sealbook-core`'s as of the client unification's phase 8, so the key list, the
 * trimming, the fallback titles and the omit-rather-than-null rule are one
 * implementation rather than three. What stays here is this app's view model and
 * everything above the payload: sorting, previews, word counts and the notebook
 * tone.
 */
object NoteSerialization {

    fun serializeNote(draft: NoteDraft, now: String = Instant.now().toString()): String =
        noteWrite(
            CoreNoteDraft(
                title = draft.title,
                body = draft.body,
                notebookId = draft.notebookId,
                parentId = draft.parentId,
                attachments = draft.attachments,
                tags = draft.tags,
                createdAt = draft.createdAt,
                // This app does manage pinning, so it writes the key. A host
                // that does not passes null and core leaves it as stored.
                pinned = draft.pinned,
                raw = draft.raw,
            ),
            now,
        )

    fun parseNote(id: String, raw: String): Note = noteParse(id, raw).toNote()

    private fun CoreNote.toNote(): Note = Note(
        id = id,
        title = title,
        body = body,
        notebookId = notebookId,
        parentId = parentId,
        pinned = pinned ?: false,
        createdAt = createdAt,
        updatedAt = updatedAt,
        attachments = attachments,
        tags = tags,
        readable = readable,
        raw = raw,
    )

    /**
     * A rename passes the stored [color] back, or the write clears it. Left out,
     * [archived] and [hideFromAll] are read from [previousRaw] so a rename never
     * un-archives or un-hides. The parent is kept the same way unless
     * [moveParent] is set, when [parentId] is the new one and null is the top
     * level.
     */
    fun serializeNotebook(
        name: String,
        previousRaw: String? = null,
        color: String? = null,
        archived: Boolean? = null,
        hideFromAll: Boolean? = null,
        parentId: String? = null,
        moveParent: Boolean = false,
        now: String = Instant.now().toString(),
    ): String {
        val stored = previousRaw?.let { notebookParse("", it) }
        return notebookWrite(
            name,
            if (moveParent) parentId else stored?.parentId,
            color,
            archived ?: stored?.archived ?: false,
            hideFromAll ?: stored?.hideFromAll ?: false,
            previousRaw,
            now,
        )
    }

    fun parseNotebook(id: String, raw: String): Notebook =
        notebookParse(id, raw).let {
            Notebook(
                id = it.id,
                name = it.name,
                parentId = it.parentId,
                color = it.color,
                archived = it.archived,
                hideFromAll = it.hideFromAll,
                readable = it.readable,
                raw = it.raw,
            )
        }

    fun resolveNotebookId(notebookId: String?): String = coreResolveNotebookId(notebookId)

    fun sortNotebooks(notebooks: List<Notebook>): List<Notebook> =
        notebooks.orderedContainers(DEFAULT_NOTEBOOK_ID, { it.id }, { it.name })

    fun notebookNameById(notebooks: List<Notebook>, notebookId: String?): String =
        coreNotebookNameById(
            notebooks.map { CoreNotebook(
                    id = it.id,
                    name = it.name,
                    parentId = it.parentId,
                    color = it.color,
                    archived = it.archived,
                    hideFromAll = it.hideFromAll,
                    trashedAt = null,
                    createdAt = null,
                    updatedAt = null,
                    readable = it.readable,
                    raw = it.raw,
                ) },
            notebookId,
        )

    /**
     * Most recently edited first, then by title so the order is total. A pin set
     * on another device is kept in the note but does not reorder it, as on web.
     */
    fun sortNotes(notes: List<Note>): List<Note> =
        notes.orderedByRecency({ it.title }, { it.updatedAt ?: it.createdAt })

    /** [notes] in the order [sort] names, those that tie in the order of [sortNotes]. */
    fun sortNotes(notes: List<Note>, sort: NoteSort): List<Note> {
        val recent = sortNotes(notes)
        return when (sort) {
            NoteSort.UPDATED -> recent
            NoteSort.CREATED_NEWEST -> recent.map { createdAt(it) to it }.sortedByDescending { it.first }.map { it.second }
            NoteSort.CREATED_OLDEST -> recent.map { createdAt(it) to it }.sortedBy { it.first }.map { it.second }
            NoteSort.TITLE_ASC -> DriveOrder.byName(recent) { it.title }
            NoteSort.TITLE_DESC -> DriveOrder.byName(recent, descending = true) { it.title }
        }
    }

    private fun createdAt(note: Note): Instant =
        note.createdAt?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() } ?: Instant.EPOCH

    /**
     * One line of plain text for a list row. The body is sliced before the
     * markers are stripped, so a megabyte-long note costs the same as a short
     * one.
     */
    fun notePreview(body: String, max: Int = 140): String {
        val head = body.take(max * 4)
        val plain = Markdown.stripMarkdown(head).ifEmpty { Markdown.withoutProse(head) }
        if (plain.length <= max) return plain
        val cut = plain.take(max)
        val space = cut.lastIndexOf(' ')
        val kept = if (space > max / 2) cut.take(space) else cut
        return "${kept.trimEnd()}..."
    }

    /**
     * Mirrors `MAX_PADDED_OBJECT_SIZE` in `sealbook-protocol`. A write past it is
     * a 400 from the server, so it is worth catching before the upload rather
     * than halfway through an import.
     */
    const val MAX_PADDED_OBJECT_SIZE = 8 * 1024 * 1024

    /** The envelope's other keys: version, contentType, tombstone, revision. */
    private const val ENVELOPE_OVERHEAD = 256

    /**
     * Bytes this note will occupy once sealed.
     *
     * The body is JSON-escaped twice, once into the note payload and again into
     * the sealed envelope that carries it, so a newline costs four bytes rather
     * than one. Measuring the encoded payload is the only way to get this right.
     */
    fun noteByteSize(draft: NoteDraft): Int {
        val payload = JSONObject.quote(serializeNote(draft))
        return payload.toByteArray(Charsets.UTF_8).size + ENVELOPE_OVERHEAD
    }

    fun noteFitsObjectLimit(draft: NoteDraft): Boolean =
        noteByteSize(draft) + 4 <= MAX_PADDED_OBJECT_SIZE

    fun noteMatches(note: Note, query: String): Boolean {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return true
        // Title first: it is short, and it is what a search usually reaches for.
        if (note.title.lowercase().contains(needle)) return true
        if (note.tags.any { it.lowercase().contains(needle) }) return true
        return note.body.lowercase().contains(needle)
    }

    private val WORD = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’_-]*")

    private val TABLE_LAYOUT_LINE = Regex("^<!-- sealbook:table .*-->\\s*$", RegexOption.MULTILINE)

    /**
     * Runs beginning with a letter or digit, so markdown punctuation does not
     * count. A table's layout comment is bookkeeping, not text.
     */
    fun noteWordCount(body: String): Int = WORD.findAll(TABLE_LAYOUT_LINE.replace(body, "")).count()

    /** The core tone as the opaque ARGB value Compose's `Color` takes. */
    fun notebookTone(id: String, color: String? = null): Long =
        0xFF000000L or coreNotebookTone(id, color).removePrefix("#").toLong(16)

    fun notebookTone(notebook: Notebook): Long = notebookTone(notebook.id, notebook.color)

    /** A nested notebook wears the colour of the top-level notebook it sits under. */
    fun notebookTone(notebooks: List<Notebook>, notebook: Notebook): Long =
        notebookTone(NotebookTree.root(notebooks, notebook.id) ?: notebook)

    /** The tone of a note's notebook, by its stored colour when the notebook is in hand. */
    fun notebookTone(notebooks: List<Notebook>, notebookId: String?): Long {
        val id = resolveNotebookId(notebookId)
        val notebook = notebooks.firstOrNull { it.id == id } ?: return notebookTone(id)
        return notebookTone(notebooks, notebook)
    }

    fun emptyNoteDraft(notebookId: String): NoteDraft =
        NoteDraft(notebookId = resolveNotebookId(notebookId))
}
