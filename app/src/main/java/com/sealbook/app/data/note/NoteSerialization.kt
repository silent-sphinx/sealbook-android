package com.sealbook.app.data.note

import com.sealbook.app.data.model.*
import com.sealbook.app.data.payload.PAYLOAD_SCHEMA_VERSION
import com.sealbook.app.data.payload.mergePayload
import org.json.JSONObject
import java.time.Instant

/**
 * The wire form of a note and a notebook.
 *
 * This is the plaintext inside the sealed envelope, shared with every other
 * client, so a key this writes that the others do not read shows up as a note
 * losing a field on a round trip. Absent optional values are omitted rather
 * than written as null, so a reader predating a field sees the shape it expects.
 */
object NoteSerialization {

    /** Every key this build writes for a note. See [mergePayload]. */
    private val NOTE_KEYS = listOf(
        "@type",
        "version",
        "title",
        "body",
        "notebookId",
        "parentId",
        "createdAt",
        "updatedAt",
        "pinned",
    )

    private val NOTEBOOK_KEYS = listOf("@type", "version", "name")

    fun serializeNote(draft: NoteDraft, now: String = Instant.now().toString()): String {
        val root = JSONObject().apply {
            put("@type", "Note")
            put("version", PAYLOAD_SCHEMA_VERSION)
            put("title", draft.title.trim())
            put("body", draft.body)
            put("notebookId", resolveNotebookId(draft.notebookId))
            draft.parentId?.takeIf { it.isNotBlank() }?.let { put("parentId", it) }
            put("createdAt", draft.createdAt ?: now)
            put("updatedAt", now)
            put("pinned", draft.pinned)
        }
        return mergePayload(draft.raw, root, NOTE_KEYS)
    }

    fun parseNote(id: String, raw: String): Note {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            // A payload that will not parse still has to render as something the
            // user can find and delete, rather than taking the list down.
            return Note(
                id = id,
                title = "Unreadable note",
                body = raw,
                notebookId = DEFAULT_NOTEBOOK_ID,
                raw = raw,
            )
        }
        return Note(
            id = id,
            title = root.optString("title").trim().ifEmpty { UNTITLED_NOTE_TITLE },
            body = if (root.isNull("body")) "" else root.optString("body", ""),
            notebookId = resolveNotebookId(root.optString("notebookId")),
            parentId = root.optString("parentId").trim().ifEmpty { null },
            pinned = root.optBoolean("pinned", false),
            createdAt = root.optString("createdAt").trim().ifEmpty { null },
            updatedAt = root.optString("updatedAt").trim().ifEmpty { null },
            raw = raw,
        )
    }

    fun serializeNotebook(name: String, previousRaw: String? = null): String {
        val root = JSONObject().apply {
            put("@type", "Notebook")
            put("version", PAYLOAD_SCHEMA_VERSION)
            put("name", name.trim())
        }
        return mergePayload(previousRaw, root, NOTEBOOK_KEYS)
    }

    fun parseNotebook(id: String, raw: String): Notebook {
        if (id == DEFAULT_NOTEBOOK_ID) {
            val stored = try {
                JSONObject(raw).optString("name").trim()
            } catch (_: Exception) {
                ""
            }
            return Notebook(id = id, name = stored.ifEmpty { DEFAULT_NOTEBOOK_NAME }, raw = raw)
        }
        val name = try {
            JSONObject(raw).optString("name").trim().ifEmpty { UNTITLED_NOTEBOOK_NAME }
        } catch (_: Exception) {
            UNTITLED_NOTEBOOK_NAME
        }
        return Notebook(id = id, name = name, raw = raw)
    }

    fun resolveNotebookId(notebookId: String?): String =
        notebookId?.trim()?.ifEmpty { null } ?: DEFAULT_NOTEBOOK_ID

    fun sortNotebooks(notebooks: List<Notebook>): List<Notebook> =
        notebooks.sortedWith(
            compareBy<Notebook> { if (it.id == DEFAULT_NOTEBOOK_ID) 0 else 1 }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )

    fun notebookNameById(notebooks: List<Notebook>, notebookId: String?): String {
        val id = resolveNotebookId(notebookId)
        return notebooks.firstOrNull { it.id == id }?.name ?: DEFAULT_NOTEBOOK_NAME
    }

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
