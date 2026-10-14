package com.sealbook.app.data.bookmark

import com.sealbook.app.data.model.BookmarkCollection
import com.sealbook.app.data.model.DEFAULT_BOOKMARK_COLLECTION_ID

/**
 * The collection tree.
 *
 * A collection points at its parent, so the shape lives in the collections
 * rather than in a stored tree. Nothing validates those pointers: two devices
 * editing offline can each make the other's collection the parent, and one whose
 * parent was deleted keeps pointing at an id that is gone. Both are read here as
 * "no parent" rather than being allowed to hide a collection or spin a walk
 * forever. The same rules as `NoteTree`, over collections instead of notes.
 */
object CollectionTree {

    data class Node(
        val collection: BookmarkCollection,
        val depth: Int,
        val children: List<Node>,
    )

    private fun resolveParent(id: String, byId: Map<String, BookmarkCollection>): String? {
        val parentId = byId[id]?.parentId
        if (parentId.isNullOrEmpty() || parentId == id || !byId.containsKey(parentId)) return null
        val seen = mutableSetOf(id)
        var cursor: String? = parentId
        while (cursor != null) {
            if (cursor in seen) return null
            seen.add(cursor)
            val next = byId[cursor]?.parentId
            cursor = if (next != null && byId.containsKey(next)) next else null
        }
        return parentId
    }

    fun build(collections: List<BookmarkCollection>): List<Node> {
        val byId = collections.associateBy { it.id }
        val children = mutableMapOf<String?, MutableList<BookmarkCollection>>()
        for (collection in collections) {
            val parent = resolveParent(collection.id, byId)
            children.getOrPut(parent) { mutableListOf() }.add(collection)
        }
        fun walk(parent: String?, depth: Int): List<Node> =
            BookmarkSerialization.sortCollections(children[parent] ?: emptyList()).map { collection ->
                Node(collection = collection, depth = depth, children = walk(collection.id, depth + 1))
            }
        return walk(null, 0)
    }

    /** Depth-first order, which is the order the sheet draws rows in. */
    fun flatten(nodes: List<Node>): List<Node> {
        val out = mutableListOf<Node>()
        fun walk(list: List<Node>) {
            for (node in list) {
                out.add(node)
                walk(node.children)
            }
        }
        walk(nodes)
        return out
    }

    /** The collection and every one nested under it, itself first. */
    fun subtree(collections: List<BookmarkCollection>, id: String): List<String> {
        val byId = collections.associateBy { it.id }
        val childrenOf = mutableMapOf<String, MutableList<String>>()
        for (collection in collections) {
            val parent = resolveParent(collection.id, byId) ?: continue
            childrenOf.getOrPut(parent) { mutableListOf() }.add(collection.id)
        }
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        val stack = ArrayDeque<String>()
        stack.addLast(id)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (!seen.add(current)) continue
            out.add(current)
            childrenOf[current]?.forEach { stack.addLast(it) }
        }
        return out
    }

    /**
     * Whether [id] may be moved under [parentId].
     *
     * The default collection is kept at the top level: it is the fallback every
     * bookmark without a collection resolves to, and burying it would hide that.
     */
    fun canMove(collections: List<BookmarkCollection>, id: String, parentId: String?): Boolean {
        if (id == DEFAULT_BOOKMARK_COLLECTION_ID) return parentId == null
        if (parentId == null) return true
        if (parentId == id) return false
        if (collections.none { it.id == parentId }) return false
        return parentId !in subtree(collections, id)
    }

    /** The parent a collection actually resolves to, for a caller promoting its children. */
    fun parentOf(collections: List<BookmarkCollection>, id: String): String? =
        resolveParent(id, collections.associateBy { it.id })
}
