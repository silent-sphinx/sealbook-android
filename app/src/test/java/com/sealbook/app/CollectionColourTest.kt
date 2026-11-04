package com.sealbook.app

import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.components.COLLECTION_PALETTE
import com.sealbook.app.ui.components.nextPaletteColor
import com.sealbook.app.viewmodel.BookmarksUiState
import org.junit.Assert.*
import org.junit.Test

class CollectionColourTest {

    @Test
    fun thePaletteHoldsCoresFallbackTones() {
        val hexes = COLLECTION_PALETTE.flatten().map { it.hex }
        assertEquals(33, hexes.toSet().size)
        listOf("#7aa2f7", "#9ece6a", "#bb9af7", "#e0af68", "#7dcfff", "#f7768e", "#ff9e64", "#73daca")
            .forEach { assertTrue(it, it in COLLECTION_PALETTE[1].map { s -> s.hex }) }
    }

    @Test
    fun aNewCollectionTakesTheFirstUnusedBaseTone() {
        assertEquals("#ff9e64", nextPaletteColor(listOf("#F7768E"), "#7aa2f7"))
        assertEquals("#7aa2f7", nextPaletteColor(COLLECTION_PALETTE[1].map { it.hex }, "#7aa2f7"))
    }

    @Test
    fun anAddressBookColourIsWrittenAndARenameKeepsIt() {
        val coloured = ContactSerialization.serializeAddressBook("Work", color = { "#9d9cf7" })
        assertEquals("#9d9cf7", ContactSerialization.parseAddressBook("b", coloured).color)

        val renamed = ContactSerialization.serializeAddressBook("Office", coloured)
        assertEquals("#9d9cf7", ContactSerialization.parseAddressBook("b", renamed).color)

        val cleared = ContactSerialization.serializeAddressBook("Office", renamed, color = { null })
        assertNull(ContactSerialization.parseAddressBook("b", cleared).color)
    }

    @Test
    fun aCollectionColourAndHideFromAllAreWrittenAndARenameKeepsThem() {
        val first = BookmarkSerialization.serializeCollection("Reading", color = { "#c06aa6" }, hideFromAll = true)
        val renamed = BookmarkSerialization.serializeCollection("Later", previousRaw = first)
        val parsed = BookmarkSerialization.parseCollection("c", renamed)
        assertEquals("#c06aa6", parsed.color)
        assertTrue(parsed.hideFromAll)

        val shown = BookmarkSerialization.serializeCollection("Later", previousRaw = renamed, hideFromAll = false)
        assertFalse(BookmarkSerialization.parseCollection("c", shown).hideFromAll)
    }

    @Test
    fun allBookmarksLeavesOutHiddenCollectionsAndTheirChildren() {
        val collections = listOf(
            BookmarkCollection(id = "hidden", name = "Hidden", hideFromAll = true),
            BookmarkCollection(id = "child", name = "Child", parentId = "hidden"),
            BookmarkCollection(id = "shown", name = "Shown"),
        )
        val bookmarks = listOf("hidden", "child", "shown").map {
            Bookmark(id = "b-$it", url = "https://$it.example", title = it, collectionId = it)
        }
        val all = BookmarksUiState(bookmarks = bookmarks, collections = collections)
        assertEquals(listOf("b-shown"), all.visibleBookmarks.map { it.id })

        val scoped = all.copy(selectedCollectionId = "hidden")
        assertEquals(setOf("b-hidden", "b-child"), scoped.visibleBookmarks.map { it.id }.toSet())
    }
}
