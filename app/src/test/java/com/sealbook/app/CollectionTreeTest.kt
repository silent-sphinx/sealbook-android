package com.sealbook.app

import com.sealbook.app.data.bookmark.CollectionTree
import com.sealbook.app.data.model.BookmarkCollection
import com.sealbook.app.data.model.DEFAULT_BOOKMARK_COLLECTION_ID
import org.junit.Assert.*
import org.junit.Test

class CollectionTreeTest {

    private fun collection(id: String, name: String, parentId: String? = null) =
        BookmarkCollection(id = id, name = name, parentId = parentId)

    @Test
    fun childrenNestUnderTheirParent() {
        val collections = listOf(
            collection("root", "Root"),
            collection("child", "Child", "root"),
            collection("grandchild", "Grandchild", "child"),
        )
        val flat = CollectionTree.flatten(CollectionTree.build(collections))

        assertEquals(listOf("root", "child", "grandchild"), flat.map { it.collection.id })
        assertEquals(listOf(0, 1, 2), flat.map { it.depth })
    }

    @Test
    fun aMissingParentSitsAtTheTopLevel() {
        val collections = listOf(collection("orphan", "Orphan", "gone"))
        val flat = CollectionTree.flatten(CollectionTree.build(collections))

        assertEquals(1, flat.size)
        assertEquals(0, flat.first().depth)
    }

    @Test
    fun aCycleDoesNotHideACollectionOrSpinForever() {
        val collections = listOf(
            collection("a", "A", "b"),
            collection("b", "B", "a"),
        )
        val flat = CollectionTree.flatten(CollectionTree.build(collections))

        assertEquals(setOf("a", "b"), flat.map { it.collection.id }.toSet())
        assertTrue(flat.all { it.depth == 0 })
    }

    @Test
    fun theSubtreeIsTheCollectionAndEverythingUnderIt() {
        val collections = listOf(
            collection("root", "Root"),
            collection("child", "Child", "root"),
            collection("grandchild", "Grandchild", "child"),
            collection("other", "Other"),
        )
        assertEquals(
            setOf("root", "child", "grandchild"),
            CollectionTree.subtree(collections, "root").toSet(),
        )
        assertEquals(listOf("other"), CollectionTree.subtree(collections, "other"))
    }

    @Test
    fun aCollectionCannotBeMovedInsideItself() {
        val collections = listOf(
            collection("root", "Root"),
            collection("child", "Child", "root"),
        )
        assertFalse(CollectionTree.canMove(collections, "root", "root"))
        assertFalse(CollectionTree.canMove(collections, "root", "child"))
        assertFalse(CollectionTree.canMove(collections, "root", "gone"))
        assertTrue(CollectionTree.canMove(collections, "child", null))
        assertTrue(CollectionTree.canMove(collections, "root", null))
    }

    @Test
    fun theDefaultCollectionStaysAtTheTopLevel() {
        val collections = listOf(
            collection(DEFAULT_BOOKMARK_COLLECTION_ID, "Default Collection"),
            collection("other", "Other"),
        )
        assertFalse(CollectionTree.canMove(collections, DEFAULT_BOOKMARK_COLLECTION_ID, "other"))
        assertTrue(CollectionTree.canMove(collections, DEFAULT_BOOKMARK_COLLECTION_ID, null))
    }

    @Test
    fun theResolvedParentIsWhatAPromotionUses() {
        val collections = listOf(
            collection("root", "Root"),
            collection("child", "Child", "root"),
            collection("orphan", "Orphan", "gone"),
        )
        assertEquals("root", CollectionTree.parentOf(collections, "child"))
        assertNull(CollectionTree.parentOf(collections, "root"))
        assertNull(CollectionTree.parentOf(collections, "orphan"))
    }
}
