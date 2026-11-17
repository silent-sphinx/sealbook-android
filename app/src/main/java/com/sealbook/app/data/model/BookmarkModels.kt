package com.sealbook.app.data.model

import uniffi.sealbook_core.CoreBookmarkSort

/**
 * One bookmark as it is drafted, before it has an object id.
 *
 * [raw] is the payload this draft was parsed from, when it came from one. A save
 * merges onto it, so a field written by a newer build survives an edit here
 * rather than being dropped.
 */
data class BookmarkDraft(
    val url: String = "",
    /** Optional: an empty title lists as the address, which is what is recognisable. */
    val title: String = "",
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val collectionId: String = DEFAULT_BOOKMARK_COLLECTION_ID,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val raw: String? = null,
)

/**
 * The orders the bookmark list can be put in. [core] is the order core applies;
 * [key] is what a device stores, and matches the web's.
 */
enum class BookmarkSort(val key: String, val label: String, val core: CoreBookmarkSort) {
    UPDATED("updated", "Recently updated", CoreBookmarkSort.UPDATED),
    ADDED_NEWEST("added-newest", "Newest added", CoreBookmarkSort.ADDED_NEWEST),
    ADDED_OLDEST("added-oldest", "Oldest added", CoreBookmarkSort.ADDED_OLDEST),
    TITLE_ASC("title-asc", "Title A to Z", CoreBookmarkSort.TITLE_ASC),
    TITLE_DESC("title-desc", "Title Z to A", CoreBookmarkSort.TITLE_DESC),
    SITE("site", "Site A to Z", CoreBookmarkSort.SITE);

    companion object {
        fun fromKey(key: String?): BookmarkSort = entries.firstOrNull { it.key == key } ?: UPDATED
    }
}

data class Bookmark(
    val id: String,
    val url: String,
    val title: String,
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val collectionId: String = DEFAULT_BOOKMARK_COLLECTION_ID,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    /** True when [title] is the address, listed in place of one that is not stored. */
    val derivedTitle: Boolean = false,
    /** False for a payload from a newer schema major, which is not written over. */
    val readable: Boolean = true,
    val raw: String = "",
) {
    /** A draft starts from the stored title, never the listed fallback. */
    fun toDraft(): BookmarkDraft = BookmarkDraft(
        url = url,
        title = if (derivedTitle) "" else title,
        notes = notes,
        tags = tags,
        collectionId = collectionId,
        createdAt = createdAt,
        updatedAt = updatedAt,
        raw = raw,
    )
}

/**
 * A collection of bookmarks.
 *
 * [parentId] nests collections, so the sidebar is a tree rather than a flat
 * list. Absent for a collection at the top level.
 */
data class BookmarkCollection(
    val id: String,
    val name: String,
    val parentId: String? = null,
    /** Set on a top-level collection; null means one derived from the id. */
    val color: String? = null,
    /** Leaves the collection out of All bookmarks. */
    val hideFromAll: Boolean = false,
    /** Put away on another client; this build keeps the flag but does not list by it yet. */
    val archived: Boolean = false,
    val readable: Boolean = true,
    val raw: String = "",
)

const val BOOKMARK_CONTENT_TYPE = "application/sealbook.bookmark+json"
const val BOOKMARK_COLLECTION_CONTENT_TYPE = "application/sealbook.bookmark-collection+json"

/**
 * The collection every account has, reserved under a fixed id by
 * `sealbook-protocol` so each client recognises the one the others created.
 */
const val DEFAULT_BOOKMARK_COLLECTION_ID = "00000000-0000-0000-0000-000000000005"
const val DEFAULT_BOOKMARK_COLLECTION_NAME = "Default Collection"

/** No collection filter at all, as opposed to any particular collection's id. */
const val ALL_COLLECTIONS = "all"
const val UNTITLED_BOOKMARK_TITLE = "Untitled bookmark"
const val UNTITLED_COLLECTION_NAME = "Untitled"
