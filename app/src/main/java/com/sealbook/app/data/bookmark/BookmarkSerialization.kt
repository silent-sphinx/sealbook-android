package com.sealbook.app.data.bookmark

import com.sealbook.app.data.orderedByRecency
import com.sealbook.app.data.orderedContainers
import com.sealbook.app.data.model.*
import org.json.JSONObject
import uniffi.sealbook_core.CoreBookmark
import uniffi.sealbook_core.CoreBookmarkCollection
import uniffi.sealbook_core.CoreBookmarkCollectionDraft
import uniffi.sealbook_core.CoreBookmarkDraft
import uniffi.sealbook_core.CoreBookmarkOrderItem
import uniffi.sealbook_core.bookmarkCollectionNameById as coreCollectionNameById
import uniffi.sealbook_core.bookmarkCollectionParse
import uniffi.sealbook_core.bookmarkCollectionTone
import uniffi.sealbook_core.bookmarkCollectionWrite
import uniffi.sealbook_core.bookmarkParse
import uniffi.sealbook_core.bookmarkWrite
import uniffi.sealbook_core.normalizeTags as coreNormalizeTags
import uniffi.sealbook_core.orderBookmarks
import uniffi.sealbook_core.normalizeUrl as coreNormalizeUrl
import uniffi.sealbook_core.resolveCollectionId as coreResolveCollectionId
import java.net.URI
import java.time.Instant

/**
 * The wire form of a bookmark and a collection.
 *
 * This is the plaintext inside the sealed envelope, shared with every other
 * client, and the one layer with no server check behind it. Both the writer and
 * the reader are `sealbook-core`'s as of the client unification's phase 8, so the
 * key list, the trimming, the address normalisation and the omit-rather-than-null
 * rule are one implementation rather than four. What stays here is this app's
 * view model and everything above the payload: sorting, search and validation.
 */
object BookmarkSerialization {

    fun serializeBookmark(draft: BookmarkDraft, now: String = Instant.now().toString()): String =
        bookmarkWrite(
            CoreBookmarkDraft(
                url = draft.url,
                title = draft.title,
                notes = draft.notes,
                tags = draft.tags,
                collectionId = draft.collectionId,
                createdAt = draft.createdAt,
                raw = draft.raw,
            ),
            now,
        )

    fun parseBookmark(id: String, raw: String): Bookmark = bookmarkParse(id, raw).toBookmark()

    private fun CoreBookmark.toBookmark(): Bookmark = Bookmark(
        id = id,
        url = url,
        title = title,
        derivedTitle = derivedTitle,
        notes = notes,
        tags = tags,
        collectionId = collectionId,
        createdAt = createdAt,
        updatedAt = updatedAt,
        readable = readable,
        raw = raw,
    )

    /**
     * Carries the stored colour and hide-from-all flag from [previousRaw]
     * unless [color] or [hideFromAll] replaces them, so a rename or a move
     * keeps both.
     */
    fun serializeCollection(
        name: String,
        parentId: String? = null,
        previousRaw: String? = null,
        color: (String?) -> String? = { it },
        hideFromAll: Boolean? = null,
        archived: Boolean? = null,
        now: String = Instant.now().toString(),
    ): String {
        val stored = previousRaw?.let { bookmarkCollectionParse("", it) }
        return bookmarkCollectionWrite(
            CoreBookmarkCollectionDraft(
                name = name,
                parentId = parentId,
                color = color(stored?.color),
                hideFromAll = hideFromAll ?: stored?.hideFromAll ?: false,
                archived = archived ?: stored?.archived ?: false,
                raw = previousRaw,
            ),
            now,
        )
    }

    fun parseCollection(id: String, raw: String): BookmarkCollection =
        bookmarkCollectionParse(id, raw).toCollection()

    private fun CoreBookmarkCollection.toCollection(): BookmarkCollection = BookmarkCollection(
        id = id,
        name = name,
        parentId = parentId,
        color = color,
        hideFromAll = hideFromAll,
        archived = archived,
        readable = readable,
        raw = raw,
    )

    private fun BookmarkCollection.toCore(): CoreBookmarkCollection = CoreBookmarkCollection(
        id = id,
        name = name,
        parentId = parentId,
        color = color,
        hideFromAll = hideFromAll,
        archived = archived,
        trashedAt = null,
        createdAt = null,
        updatedAt = null,
        readable = readable,
        raw = raw,
    )

    fun toCore(collections: List<BookmarkCollection>): List<CoreBookmarkCollection> =
        collections.map { it.toCore() }

    fun resolveCollectionId(collectionId: String?): String = coreResolveCollectionId(collectionId)

    /** Trimmed, de-duplicated case-insensitively, and capped. */
    fun normalizeTags(tags: List<String>): List<String> = coreNormalizeTags(tags)

    /** The comma separated form the tag field is typed and shown in. */
    fun parseTagInput(input: String): List<String> = normalizeTags(input.split(','))

    fun formatTagInput(tags: List<String>): String = tags.joinToString(", ")

    /**
     * The URL as it should be stored: trimmed, and given an `https://` scheme
     * when the user typed a bare host. Core decides.
     */
    fun normalizeUrl(url: String): String = coreNormalizeUrl(url)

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
        bookmarks.orderedByRecency({ it.title }, { it.updatedAt ?: it.createdAt })

    /**
     * The bookmarks in the chosen order. Core owns the comparison, so Android and
     * the web list the same vault the same way.
     */
    fun sortBookmarksBy(bookmarks: List<Bookmark>, sort: BookmarkSort): List<Bookmark> {
        if (sort == BookmarkSort.UPDATED) return sortBookmarks(bookmarks)
        val ids = orderBookmarks(
            bookmarks.mapIndexed { index, bookmark ->
                CoreBookmarkOrderItem(
                    index.toString(),
                    bookmark.title,
                    bookmark.url,
                    bookmark.createdAt,
                    bookmark.updatedAt,
                )
            },
            sort.core,
        )
        return ids.map { bookmarks[it.toInt()] }
    }

    fun sortCollections(collections: List<BookmarkCollection>): List<BookmarkCollection> =
        collections.orderedContainers(DEFAULT_BOOKMARK_COLLECTION_ID, { it.id }, { it.name })

    fun collectionNameById(collections: List<BookmarkCollection>, collectionId: String?): String =
        coreCollectionNameById(collections.map { it.toCore() }, collectionId)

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
     * A collection's colour as ARGB: its root's explicit colour, or one hashed
     * from the root's id. Core decides, so a nested collection lands on the same
     * tone here as on every other client.
     */
    fun collectionTone(collections: List<BookmarkCollection>, id: String): Long {
        val hex = bookmarkCollectionTone(collections.map { it.toCore() }, id).removePrefix("#")
        val rgb = hex.toLongOrNull(16)?.takeIf { hex.length == 6 } ?: return 0xFF7AA2F7
        return 0xFF000000 or rgb
    }

    fun emptyBookmarkDraft(collectionId: String): BookmarkDraft =
        BookmarkDraft(collectionId = resolveCollectionId(collectionId))
}
