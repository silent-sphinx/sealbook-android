package com.sealbook.app.data.bookmark

import com.sealbook.app.data.model.Bookmark
import com.sealbook.app.data.model.BookmarkCollection
import com.sealbook.app.data.model.BookmarkDraft
import com.sealbook.app.data.model.DEFAULT_BOOKMARK_COLLECTION_NAME
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_core.CoreBookmarkImport
import uniffi.sealbook_core.CoreBookmarkImportOptions
import uniffi.sealbook_core.CoreImportFolder
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.bookmarkImport
import uniffi.sealbook_core.bookmarkImportFolders
import uniffi.sealbook_core.bookmarkImportPlan

/** The web client's `bookmarkExport.ts` file format, written and read the same way. */
object BookmarkExport {

    private const val TYPE = "sealbook-bookmark-export"

    data class ImportResult(
        val bookmarks: List<BookmarkDraft>,
        val skipped: Int,
        val source: CoreBookmarkImport,
    )

    data class NewCollection(val id: String, val name: String, val parentId: String?)

    /** Collections to make, parents first, then every bookmark with its collection set. */
    data class ImportPlan(
        val collections: List<NewCollection>,
        val bookmarks: List<BookmarkDraft>,
        /** Bookmarks left out because their folder is skipped. */
        val excluded: Int,
    )

    /** Every bookmark in one collection. */
    val NO_FOLDERS = CoreBookmarkImportOptions(depth = 0u, rules = emptyList())

    /** The folders of a read file as [options] would treat them, parents first. */
    fun folders(read: ImportResult, options: CoreBookmarkImportOptions): List<CoreImportFolder> =
        bookmarkImportFolders(read.source, options)

    fun hasFolders(read: ImportResult): Boolean = read.source.bookmarks.any { it.folder.isNotEmpty() }

    fun write(bookmarks: List<Bookmark>, collections: List<BookmarkCollection>, exportedAt: String): String {
        val names = collections.associate { it.id to it.name }
        val entries = JSONArray()
        for (b in bookmarks) {
            entries.put(
                JSONObject().apply {
                    put("url", b.url)
                    put("title", b.title)
                    if (b.notes.isNotEmpty()) put("notes", b.notes)
                    if (b.tags.isNotEmpty()) put("tags", JSONArray(b.tags))
                    put("collectionName", names[b.collectionId] ?: DEFAULT_BOOKMARK_COLLECTION_NAME)
                    b.createdAt?.let { put("createdAt", it) }
                    b.updatedAt?.let { put("updatedAt", it) }
                },
            )
        }
        val folders = JSONArray()
        for (c in collections) {
            folders.put(
                JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    c.parentId?.let { put("parentId", it) }
                    c.color?.let { put("color", it) }
                },
            )
        }
        return JSONObject().apply {
            put("@type", TYPE)
            put("version", 1)
            put("exportedAt", exportedAt)
            put("bookmarks", entries)
            put("collections", folders)
        }.toString(2)
    }

    /**
     * Reads a browser's HTML bookmarks export, a Sealbook export or a bare JSON array into
     * [collectionId]. Throws [IllegalArgumentException] with the sentence to show.
     */
    fun read(content: String, collectionId: String): ImportResult {
        val file = try {
            bookmarkImport(content)
        } catch (e: CoreException.Malformed) {
            throw IllegalArgumentException(e.detail)
        }
        return ImportResult(
            bookmarks = file.bookmarks.map {
                BookmarkDraft(
                    url = it.draft.url,
                    title = it.draft.title,
                    notes = it.draft.notes,
                    tags = it.draft.tags,
                    collectionId = collectionId,
                    createdAt = it.draft.createdAt,
                )
            },
            skipped = file.skipped.toInt(),
            source = file,
        )
    }

    /**
     * Where a read file's bookmarks go: all in [targetId], or in collections that mirror the file's
     * folders as [options] says, nested under the target and reusing those in [existing].
     */
    fun plan(
        read: ImportResult,
        existing: List<BookmarkCollection>,
        targetId: String,
        options: CoreBookmarkImportOptions,
    ): ImportPlan {
        val plan = bookmarkImportPlan(read.source, BookmarkSerialization.toCore(existing), targetId, options)
        return ImportPlan(
            excluded = plan.excluded.toInt(),
            collections = plan.collections.map { NewCollection(it.id, it.draft.name, it.draft.parentId) },
            bookmarks = plan.bookmarks.map {
                BookmarkDraft(
                    url = it.url,
                    title = it.title,
                    notes = it.notes,
                    tags = it.tags,
                    collectionId = it.collectionId,
                    createdAt = it.createdAt,
                )
            },
        )
    }
}
