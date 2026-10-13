package com.sealbook.app.data.note

import com.sealbook.app.data.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Notes as a file, and a file back as notes.
 *
 * The markdown bundle is the shared format with `sealbook-web`: a file written
 * there imports here and the other way round, so the boundary markers and the
 * front-matter keys are not ours to change alone.
 */
object NoteExport {

    enum class Format(val key: String) { MARKDOWN("md"), JSON("json") }

    data class Skipped(val title: String, val reason: String)

    data class ImportResult(
        val format: String,
        val notes: List<NoteDraft>,
        /** Notes dropped for being unusable, so the UI can say so. */
        val skipped: List<Skipped>,
    )

    /**
     * A bundle holds many notes in one file, so each needs a boundary a note
     * body cannot produce by accident. A bare `---` will not do: that is a
     * thematic break in markdown. The marker is the `sealbook: note` line
     * immediately after it, which is what the parser looks for.
     */
    private const val MARKER = "sealbook: note"

    // Matches the per-account byte quota, because the largest file anyone can
    // reasonably import is a full export of their own vault. A tighter limit
    // here would let you export a backup you could not restore.
    private const val MAX_IMPORT_BYTES = 128 * 1024 * 1024
    private const val MAX_IMPORTED_NOTES = 500

    private fun quote(value: String): String = JSONObject.quote(value)

    /** Accepts the quoted form this writes, and a bare value a person typed. */
    private fun unquote(value: String): String {
        val trimmed = value.trim()
        if (trimmed.startsWith("\"")) {
            try {
                val parsed = JSONArray("[$trimmed]").opt(0)
                if (parsed is String) return parsed
            } catch (_: Exception) {
                // Fall through to the raw value.
            }
        }
        return trimmed
    }

    fun serializeBundle(notes: List<Note>, notebooks: List<Notebook>): String =
        NoteSerialization.sortNotes(notes).joinToString("\n") { note ->
            val front = mutableListOf(
                "---",
                MARKER,
                "title: ${quote(note.title)}",
                "notebook: ${quote(NoteSerialization.notebookNameById(notebooks, note.notebookId))}",
                "pinned: ${note.pinned}",
            )
            note.createdAt?.let { front.add("created: ${quote(it)}") }
            note.updatedAt?.let { front.add("updated: ${quote(it)}") }
            front.add("---")
            "${front.joinToString("\n")}\n\n${note.body.trimEnd()}\n"
        }

    fun serializeJson(notes: List<Note>, notebooks: List<Notebook>): String {
        val root = JSONObject()
        root.put("version", "1.0")
        root.put("exportedAt", Instant.now().toString())
        root.put("notebooks", JSONArray().apply {
            notebooks.forEach { notebook ->
                put(JSONObject().apply {
                    put("id", notebook.id)
                    put("name", notebook.name)
                })
            }
        })
        root.put("notes", JSONArray().apply {
            NoteSerialization.sortNotes(notes).forEach { note ->
                put(JSONObject().apply {
                    put("title", note.title)
                    put("body", note.body)
                    put("notebookId", note.notebookId)
                    put("notebook", NoteSerialization.notebookNameById(notebooks, note.notebookId))
                    put("pinned", note.pinned)
                    note.createdAt?.let { put("createdAt", it) }
                    note.updatedAt?.let { put("updatedAt", it) }
                })
            }
        })
        return root.toString(2)
    }

    data class ExportData(val filename: String, val mime: String, val data: String)

    fun generate(format: Format, notes: List<Note>, notebooks: List<Notebook>): ExportData {
        val date = Instant.now().toString().take(10)
        return if (format == Format.JSON) {
            ExportData(
                filename = "sealbook-notes-backup-$date.json",
                mime = "application/json",
                data = serializeJson(notes, notebooks),
            )
        } else {
            ExportData(
                filename = "sealbook-notes-$date.md",
                mime = "text/markdown",
                data = serializeBundle(notes, notebooks),
            )
        }
    }

    /** One note as its own file, which is what the editor's share button sends. */
    fun generateSingle(note: Note): ExportData {
        val slug = note.title.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "note" }
        return ExportData(
            filename = "$slug.md",
            mime = "text/markdown",
            data = if (note.title.isBlank()) note.body else "# ${note.title}\n\n${note.body.trimEnd()}\n",
        )
    }

    private val HEADING = Regex("^ {0,3}#{1,6}[ \t]+(.*)$")

    private fun titleFromBody(body: String, fallback: String): Pair<String, String> {
        val lines = body.split("\n")
        val first = lines.indexOfFirst { it.isNotBlank() }
        if (first != -1) {
            val heading = HEADING.find(lines[first])
            val title = heading?.groupValues?.get(1)?.trim()
            if (!title.isNullOrEmpty()) {
                // The heading becomes the title rather than being repeated.
                return title to lines.drop(first + 1).joinToString("\n").trim()
            }
        }
        return fallback to body.trim()
    }

    private fun draftFrom(
        title: String,
        body: String,
        notebookId: String,
        pinned: Boolean = false,
        createdAt: String? = null,
        updatedAt: String? = null,
    ): NoteDraft = NoteDraft(
        title = title.trim().ifEmpty { UNTITLED_NOTE_TITLE },
        // Imported text comes from exporters that spell a table loosely, and the
        // renderer would otherwise flatten what it cannot read into a paragraph.
        body = Markdown.repairPipeTables(body),
        notebookId = NoteSerialization.resolveNotebookId(notebookId),
        pinned = pinned,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun parseMarkdownBundle(
        content: String,
        filename: String,
        targetNotebookId: String,
    ): List<NoteDraft> {
        val lines = content.replace(Regex("\r\n?"), "\n").split("\n")
        val starts = mutableListOf<Int>()
        for (i in 0 until lines.size - 1) {
            if (lines[i].trim() == "---" && lines[i + 1].trim() == MARKER) starts.add(i)
        }

        // No marker: a markdown file from somewhere else, which is one note.
        if (starts.isEmpty()) {
            val fallback = filename.replace(Regex("\\.[^.]*$"), "").ifEmpty { "Imported note" }
            val (title, body) = titleFromBody(content, fallback)
            return if (body.isNotEmpty() || title.isNotEmpty()) {
                listOf(draftFrom(title, body, targetNotebookId))
            } else {
                emptyList()
            }
        }

        val drafts = mutableListOf<NoteDraft>()
        for (index in starts.indices) {
            val start = starts[index]
            val end = if (index + 1 < starts.size) starts[index + 1] else lines.size
            var cursor = start + 2
            val fields = mutableMapOf<String, String>()
            while (cursor < end && lines[cursor].trim() != "---") {
                val split = lines[cursor].indexOf(':')
                if (split > 0) {
                    fields[lines[cursor].substring(0, split).trim().lowercase()] =
                        lines[cursor].substring(split + 1)
                }
                cursor += 1
            }
            val body = lines.subList(minOf(cursor + 1, end), end).joinToString("\n").trim()
            val title = fields["title"]?.let { unquote(it) } ?: ""
            val resolved = if (title.isNotEmpty()) title to body else titleFromBody(body, UNTITLED_NOTE_TITLE)
            drafts.add(
                draftFrom(
                    title = resolved.first,
                    body = resolved.second,
                    notebookId = targetNotebookId,
                    pinned = fields["pinned"]?.trim() == "true",
                    createdAt = fields["created"]?.let { unquote(it) },
                    updatedAt = fields["updated"]?.let { unquote(it) },
                )
            )
        }
        return drafts
    }

    private fun parseJsonNotes(content: String, targetNotebookId: String): List<NoteDraft>? {
        val list: JSONArray = try {
            val trimmed = content.trim()
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONObject(trimmed).optJSONArray("notes") ?: return null
            }
        } catch (_: Exception) {
            return null
        }

        val drafts = mutableListOf<NoteDraft>()
        for (index in 0 until list.length()) {
            val entry = list.optJSONObject(index) ?: continue
            val title = if (entry.isNull("title")) "" else entry.optString("title", "")
            val body = if (entry.isNull("body")) "" else entry.optString("body", "")
            if (title.isBlank() && body.isBlank()) continue
            drafts.add(
                draftFrom(
                    title = title,
                    body = body,
                    notebookId = targetNotebookId,
                    pinned = entry.optBoolean("pinned", false),
                    createdAt = entry.optString("createdAt").trim().ifEmpty { null },
                    updatedAt = entry.optString("updatedAt").trim().ifEmpty { null },
                )
            )
        }
        return drafts
    }

    fun parseImport(
        filename: String,
        content: String,
        targetNotebookId: String = DEFAULT_NOTEBOOK_ID,
    ): ImportResult {
        if (content.length > MAX_IMPORT_BYTES) {
            throw IllegalArgumentException("Import file is too large (maximum 128 MB).")
        }
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            return ImportResult("Markdown", emptyList(), emptyList())
        }

        var format = "Markdown"
        var drafts: List<NoteDraft>? = null

        if (filename.lowercase().endsWith(".json") || trimmed.startsWith("{") || trimmed.startsWith("[")) {
            drafts = parseJsonNotes(trimmed, targetNotebookId)
            if (drafts != null) format = "JSON"
        }
        if (drafts == null) {
            drafts = parseMarkdownBundle(content, filename, targetNotebookId)
        }

        if (drafts.size > MAX_IMPORTED_NOTES) {
            throw IllegalArgumentException(
                "Import contains too many notes (maximum $MAX_IMPORTED_NOTES)."
            )
        }

        // A note over the object ceiling would be refused by the server partway
        // through the upload, so it is reported here instead.
        val notes = mutableListOf<NoteDraft>()
        val skipped = mutableListOf<Skipped>()
        for (draft in drafts) {
            if (NoteSerialization.noteFitsObjectLimit(draft)) {
                notes.add(draft)
            } else {
                skipped.add(Skipped(draft.title, "larger than the 8 MB limit for one note"))
            }
        }
        return ImportResult(format, notes, skipped)
    }
}
