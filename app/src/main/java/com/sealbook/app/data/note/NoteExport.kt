package com.sealbook.app.data.note

import com.sealbook.app.data.model.*
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreNoteFileEntry
import uniffi.sealbook_core.CoreNotebook
import uniffi.sealbook_core.notesImport
import uniffi.sealbook_core.notesWriteJson
import uniffi.sealbook_core.notesWriteMarkdown
import java.time.Instant

/**
 * Notes as a file, and a file back as notes, both done by core.
 *
 * The markdown bundle is the shared format with `sealbook-web`: a file written
 * there imports here and the other way round.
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

    private fun entryOf(note: Note) = CoreNoteFileEntry(
        title = note.title,
        body = note.body,
        notebookId = note.notebookId,
        createdAt = note.createdAt,
        updatedAt = note.updatedAt,
        pinned = note.pinned,
        tags = note.tags,
    )

    private fun notebooksOf(notebooks: List<Notebook>) =
        notebooks.map { CoreNotebook(id = it.id, name = it.name, parentId = it.parentId, color = it.color, archived = it.archived, hideFromAll = it.hideFromAll, trashedAt = null, createdAt = null, updatedAt = null, readable = it.readable, raw = it.raw) }

    fun serializeBundle(notes: List<Note>, notebooks: List<Notebook>): String =
        notesWriteMarkdown(notes.map(::entryOf), notebooksOf(notebooks))

    fun serializeJson(notes: List<Note>, notebooks: List<Notebook>): String =
        notesWriteJson(notes.map(::entryOf), notebooksOf(notebooks), Instant.now().toString())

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

    fun parseImport(
        filename: String,
        content: String,
        targetNotebookId: String = DEFAULT_NOTEBOOK_ID,
    ): ImportResult {
        val file = try {
            notesImport(filename, content, targetNotebookId)
        } catch (e: CoreException.Malformed) {
            throw IllegalArgumentException(e.detail)
        }
        return ImportResult(
            format = file.format,
            notes = file.notes.map {
                NoteDraft(
                    title = it.title,
                    body = it.body,
                    notebookId = it.notebookId,
                    pinned = it.pinned ?: false,
                    tags = it.tags,
                    createdAt = it.createdAt,
                    updatedAt = it.updatedAt,
                )
            },
            skipped = file.skipped.map { Skipped(it.title, it.reason) },
        )
    }
}
