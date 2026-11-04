package com.sealbook.app.data.bookmark

import com.sealbook.app.data.model.Bookmark
import com.sealbook.app.data.model.BookmarkCollection
import com.sealbook.app.data.model.BookmarkDraft
import com.sealbook.app.data.model.DEFAULT_BOOKMARK_COLLECTION_NAME
import org.json.JSONArray
import org.json.JSONObject

/** The web client's `bookmarkExport.ts` file format, written and read the same way. */
object BookmarkExport {

    private const val TYPE = "sealbook-bookmark-export"

    data class ImportResult(val bookmarks: List<BookmarkDraft>, val skipped: Int)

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

    /** Reads an export, or a bare JSON array of bookmarks, into [collectionId]. */
    fun read(content: String, collectionId: String): ImportResult {
        val trimmed = content.trim()
        val entries = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> JSONObject(trimmed).takeIf { it.optString("@type") == TYPE }
                ?.optJSONArray("bookmarks")
            else -> throw IllegalArgumentException("Not a valid JSON file.")
        } ?: throw IllegalArgumentException(
            "Unrecognised format. Expected a Sealbook bookmark export or a JSON array of bookmarks.",
        )

        val drafts = mutableListOf<BookmarkDraft>()
        var skipped = 0
        for (i in 0 until entries.length()) {
            val entry = entries.optJSONObject(i)
            val url = entry?.stringOrNull("url")?.trim().orEmpty()
            val title = entry?.stringOrNull("title")?.trim().orEmpty()
            if (entry == null || (url.isEmpty() && title.isEmpty())) {
                skipped++
                continue
            }
            val tags = entry.optJSONArray("tags")?.let { array ->
                (0 until array.length()).mapNotNull { array.opt(it) as? String }
            }.orEmpty()
            drafts += BookmarkDraft(
                url = url,
                title = title.ifEmpty { url },
                notes = entry.stringOrNull("notes").orEmpty(),
                tags = tags,
                collectionId = collectionId,
                createdAt = entry.stringOrNull("createdAt"),
                updatedAt = entry.stringOrNull("updatedAt"),
            )
        }
        return ImportResult(drafts, skipped)
    }

    private fun JSONObject.stringOrNull(key: String): String? = opt(key) as? String
}
