package com.sealbook.app.data.note

import com.sealbook.app.data.model.*
import org.json.JSONObject
import uniffi.sealbook_core.CoreNote
import uniffi.sealbook_core.CoreNoteDraft
import uniffi.sealbook_core.CoreNotebook
import uniffi.sealbook_core.noteParse
import uniffi.sealbook_core.noteWrite
import uniffi.sealbook_core.notebookNameById as coreNotebookNameById
import uniffi.sealbook_core.notebookParse
import uniffi.sealbook_core.notebookWrite
import uniffi.sealbook_core.resolveNotebookId as coreResolveNotebookId
import java.time.Instant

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
        readable = readable,
        raw = raw,
    )

    fun serializeNotebook(name: String, previousRaw: String? = null): String =
        notebookWrite(name, previousRaw)

    fun parseNotebook(id: String, raw: String): Notebook =
        notebookParse(id, raw).let {
            Notebook(id = it.id, name = it.name, readable = it.readable, raw = it.raw)
        }

    fun resolveNotebookId(notebookId: String?): String = coreResolveNotebookId(notebookId)

    fun sortNotebooks(notebooks: List<Notebook>): List<Notebook> =
        notebooks.sortedWith(
            compareBy<Notebook> { if (it.id == DEFAULT_NOTEBOOK_ID) 0 else 1 }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )

    fun notebookNameById(notebooks: List<Notebook>, notebookId: String?): String =
        coreNotebookNameById(
            notebooks.map { CoreNotebook(it.id, it.name, it.readable, it.raw) },
            notebookId,
        )

    /** Pinned first, then most recently edited, then by title so the order is total. */
    fun sortNotes(notes: List<Note>): List<Note> =
        notes.sortedWith(
            compareBy<Note> { if (it.pinned) 0 else 1 }
                .thenByDescending { editedAt(it) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        )

    private fun editedAt(note: Note): Long {
        val stamp = note.updatedAt ?: note.createdAt ?: return 0L
        return try {
            Instant.parse(stamp).toEpochMilli()
        } catch (_: Exception) {
            0L
        }
    }

    /**
     * One line of plain text for a list row. The body is sliced before the
     * markers are stripped, so a megabyte-long note costs the same as a short
     * one.
     */
    fun notePreview(body: String, max: Int = 140): String {
        val plain = Markdown.stripMarkdown(body.take(max * 4))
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
        return note.body.lowercase().contains(needle)
    }

    private val WORD = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’_-]*")

    /** Runs beginning with a letter or digit, so markdown punctuation does not count. */
    fun noteWordCount(body: String): Int = WORD.findAll(body).count()

    /**
     * A notebook stores no colour, so its dot derives one from the id: stable
     * across devices without adding a field the other clients would have to
     * write. Mirrors `NOTEBOOK_TONES` in `sealbook-web/src/lib/note.ts`.
     */
    private val NOTEBOOK_TONES = listOf(
        0xFF7AA2F7, 0xFF9ECE6A, 0xFFBB9AF7, 0xFFE0AF68,
        0xFF7DCFFF, 0xFFF7768E, 0xFFFF9E64, 0xFF73DACA,
    )

    fun notebookTone(id: String): Long {
        var hash = 0
        for (char in id) {
            hash = (hash * 31 + char.code)
        }
        val index = (hash.toLong() and 0xFFFFFFFFL) % NOTEBOOK_TONES.size
        return NOTEBOOK_TONES[index.toInt()]
    }

    fun emptyNoteDraft(notebookId: String): NoteDraft =
        NoteDraft(notebookId = resolveNotebookId(notebookId))
}
