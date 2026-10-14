package com.sealbook.app.data.bookmark

import com.sealbook.app.data.model.*
import com.sealbook.app.data.payload.PAYLOAD_SCHEMA_VERSION
import com.sealbook.app.data.payload.mergePayload
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.time.Instant

/**
 * The wire form of a bookmark and a collection.
 *
 * This is the plaintext inside the sealed envelope, shared with every other
 * client, so a key this writes that the others do not read shows up as a
 * bookmark losing a field on a round trip. Absent optional values are omitted
 * rather than written as null, so a reader predating a field sees the shape it
 * expects. Mirrors `sealbook-web/src/lib/bookmark.ts`.
 */
object BookmarkSerialization {

    /** Every key this build writes for a bookmark. See [mergePayload]. */
    private val BOOKMARK_KEYS = listOf(
        "@type",
        "version",
        "url",
        "title",
        "notes",
        "tags",
        "collectionId",
        "createdAt",
        "updatedAt",
    )

    private val COLLECTION_KEYS = listOf("@type", "version", "name", "parentId")

    fun serializeBookmark(draft: BookmarkDraft, now: String = Instant.now().toString()): String {
        val notes = draft.notes.trim()
        val tags = normalizeTags(draft.tags)
        val root = JSONObject().apply {
            put("@type", "Bookmark")
            put("version", PAYLOAD_SCHEMA_VERSION)
            put("url", normalizeUrl(draft.url))
            put("title", draft.title.trim())
            if (notes.isNotEmpty()) put("notes", notes)
            if (tags.isNotEmpty()) put("tags", JSONArray(tags))
            put("collectionId", resolveCollectionId(draft.collectionId))
            put("createdAt", draft.createdAt ?: now)
            put("updatedAt", now)
        }
        return mergePayload(draft.raw, root, BOOKMARK_KEYS)
    }

    fun parseBookmark(id: String, raw: String): Bookmark {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            // A payload that will not parse still has to render as something the
            // user can find and delete, rather than taking the list down.
            return Bookmark(id = id, url = "", title = "Unreadable bookmark", raw = raw)
        }
        val url = root.optString("url").trim()
        return Bookmark(
            id = id,
            url = url,
            // A bookmark saved without a title is listed by its address: it is
            // what the user would recognise, and an empty row is not findable.
            title = root.optString("title").trim()
                .ifEmpty { url.ifEmpty { UNTITLED_BOOKMARK_TITLE } },
            notes = if (root.isNull("notes")) "" else root.optString("notes", "").trim(),
            tags = normalizeTags(jsonStrings(root.optJSONArray("tags"))),
            collectionId = resolveCollectionId(root.optString("collectionId")),
            createdAt = root.optString("createdAt").trim().ifEmpty { null },
            updatedAt = root.optString("updatedAt").trim().ifEmpty { null },
            raw = raw,
        )
    }

    fun serializeCollection(
        name: String,
        parentId: String? = null,
        previousRaw: String? = null,
    ): String {
        val root = JSONObject().apply {
            put("@type", "BookmarkCollection")
            put("version", PAYLOAD_SCHEMA_VERSION)
            put("name", name.trim())
            parentId?.takeIf { it.isNotBlank() }?.let { put("parentId", it) }
        }
        return mergePayload(previousRaw, root, COLLECTION_KEYS)
    }

    fun parseCollection(id: String, raw: String): BookmarkCollection {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return BookmarkCollection(id = id, name = fallbackCollectionName(id), raw = raw)
        }
        val stored = root.optString("name").trim()
        return BookmarkCollection(
            id = id,
            name = stored.ifEmpty { fallbackCollectionName(id) },
            parentId = root.optString("parentId").trim().ifEmpty { null },
            raw = raw,
        )
    }

    private fun fallbackCollectionName(id: String): String =
        if (id == DEFAULT_BOOKMARK_COLLECTION_ID) DEFAULT_BOOKMARK_COLLECTION_NAME
        else UNTITLED_COLLECTION_NAME

    fun resolveCollectionId(collectionId: String?): String =
        collectionId?.trim()?.ifEmpty { null } ?: DEFAULT_BOOKMARK_COLLECTION_ID

    private fun jsonStrings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = mutableListOf<String>()
        for (index in 0 until array.length()) {
            // Only genuine strings: a nested object reaching the renderer as a
            // tag is the one thing this field can carry that the UI cannot draw.
            (array.opt(index) as? String)?.let { out.add(it) }
        }
        return out
    }

    /** Trimmed, de-duplicated case-insensitively, and capped. */
    private const val MAX_TAGS = 32

    fun normalizeTags(tags: List<String>): List<String> {
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (entry in tags) {
            val tag = entry.trim()
            if (tag.isEmpty()) continue
            if (!seen.add(tag.lowercase())) continue
            out.add(tag)
            if (out.size == MAX_TAGS) break
        }
        return out
    }

    /** The comma separated form the tag field is typed and shown in. */
    fun parseTagInput(input: String): List<String> = normalizeTags(input.split(','))

    fun formatTagInput(tags: List<String>): String = tags.joinToString(", ")

    private val SCHEME = Regex("^[a-z][a-z0-9+.-]*:", RegexOption.IGNORE_CASE)

    /**
     * The URL as it should be stored: trimmed, and given an `https://` scheme
     * when the user typed a bare host.
     *
     * Deliberately not a fetch or a DNS lookup. Nothing in Sealbook resolves a
     * saved URL, because doing so would tell the site in it that this account
     * holds it.
     */
    fun normalizeUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        if (SCHEME.containsMatchIn(trimmed)) return trimmed
        return "https://$trimmed"
    }

    /** Whether a URL is one a browser could open, which is all that can be checked here. */
    fun isValidUrl(url: String): Boolean {
        val normalized = normalizeUrl(url)
        if (normalized.isEmpty()) return false
        return try {
            val parsed = URI(normalized)
            val scheme = parsed.scheme?.lowercase()
            (scheme == "http" || scheme == "https") && !parsed.host.isNullOrEmpty()
        } catch (_: Exception) {
            false
        }
    }

    /** The host, for the second line of a list row. Falls back to the whole URL. */
    fun bookmarkHost(url: String): String {
        val host = try {
            URI(normalizeUrl(url)).host
        } catch (_: Exception) {
            null
        }
        return host?.removePrefix("www.")?.ifEmpty { null } ?: url
    }

    /** Most recently saved first, then by title so the order is total. */
    fun sortBookmarks(bookmarks: List<Bookmark>): List<Bookmark> =
        bookmarks.sortedWith(
            compareByDescending<Bookmark> { savedAt(it) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        )

    private fun savedAt(bookmark: Bookmark): Long {
        val stamp = bookmark.updatedAt ?: bookmark.createdAt ?: return 0L
        return try {
            Instant.parse(stamp).toEpochMilli()
        } catch (_: Exception) {
            0L
        }
    }

    fun sortCollections(collections: List<BookmarkCollection>): List<BookmarkCollection> =
        collections.sortedWith(
            compareBy<BookmarkCollection> { if (it.id == DEFAULT_BOOKMARK_COLLECTION_ID) 0 else 1 }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )

    fun collectionNameById(collections: List<BookmarkCollection>, collectionId: String?): String {
        val id = resolveCollectionId(collectionId)
        return collections.firstOrNull { it.id == id }?.name ?: DEFAULT_BOOKMARK_COLLECTION_NAME
    }

    fun bookmarkMatches(bookmark: Bookmark, query: String): Boolean {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return true
        // Title first: it is short, and it is what a search usually reaches for.
        if (bookmark.title.lowercase().contains(needle)) return true
        if (bookmark.url.lowercase().contains(needle)) return true
        if (bookmark.tags.any { it.lowercase().contains(needle) }) return true
        return bookmark.notes.lowercase().contains(needle)
    }

    /**
     * Mirrors `MAX_PADDED_OBJECT_SIZE` in `sealbook-protocol`. A write past it is
     * a 400 from the server, so it is worth catching before the upload.
     */
    const val MAX_PADDED_OBJECT_SIZE = 8 * 1024 * 1024

    /** The envelope's other keys: version, contentType, tombstone, revision. */
    private const val ENVELOPE_OVERHEAD = 256

    fun bookmarkByteSize(draft: BookmarkDraft): Int {
        val payload = JSONObject.quote(serializeBookmark(draft))
        return payload.toByteArray(Charsets.UTF_8).size + ENVELOPE_OVERHEAD
    }

    fun bookmarkFitsObjectLimit(draft: BookmarkDraft): Boolean =
        bookmarkByteSize(draft) + 4 <= MAX_PADDED_OBJECT_SIZE

    /**
     * A collection stores no colour, so its dot derives one from the id: stable
     * across devices without adding a field the other clients would have to
     * write. Mirrors `COLLECTION_TONES` in `sealbook-web/src/lib/bookmark.ts`.
     */
    private val COLLECTION_TONES = listOf(
        0xFF7AA2F7, 0xFF9ECE6A, 0xFFBB9AF7, 0xFFE0AF68,
        0xFF7DCFFF, 0xFFF7768E, 0xFFFF9E64, 0xFF73DACA,
    )

    fun collectionTone(id: String): Long {
        var hash = 0
        for (char in id) {
            hash = (hash * 31 + char.code)
        }
        val index = (hash.toLong() and 0xFFFFFFFFL) % COLLECTION_TONES.size
        return COLLECTION_TONES[index.toInt()]
    }

    fun emptyBookmarkDraft(collectionId: String): BookmarkDraft =
        BookmarkDraft(collectionId = resolveCollectionId(collectionId))
}
