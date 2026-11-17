package com.sealbook.app

import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BookmarkSerializationTest {

    @Test
    fun aBookmarkRoundTrips() {
        val draft = BookmarkDraft(
            url = "  example.com/page  ",
            title = "  A page  ",
            notes = "  why  ",
            tags = listOf("reading", "Reading", " ", "rust"),
            collectionId = "col-1",
            createdAt = "2026-01-01T00:00:00Z",
        )
        val parsed = BookmarkSerialization.parseBookmark(
            "b1",
            BookmarkSerialization.serializeBookmark(draft),
        )

        assertEquals("https://example.com/page", parsed.url)
        assertEquals("A page", parsed.title)
        assertEquals("why", parsed.notes)
        assertEquals(listOf("reading", "rust"), parsed.tags)
        assertEquals("col-1", parsed.collectionId)
        assertEquals("2026-01-01T00:00:00Z", parsed.createdAt)
        assertNotNull(parsed.updatedAt)
    }

    @Test
    fun anEmptyOptionalIsOmittedRatherThanWrittenNull() {
        val raw = BookmarkSerialization.serializeBookmark(BookmarkDraft(url = "example.com"))
        val root = JSONObject(raw)
        assertFalse("a reader predating notes must see the shape it expects", root.has("notes"))
        assertFalse(root.has("tags"))
    }

    @Test
    fun aBookmarkWithNoTitleListsAsItsAddress() {
        val raw = BookmarkSerialization.serializeBookmark(BookmarkDraft(url = "example.com/x"))
        assertEquals("https://example.com/x", BookmarkSerialization.parseBookmark("b2", raw).title)
    }

    @Test
    fun theWebClientsPayloadParsesHere() {
        // Written by `serializeBookmark` in sealbook-web.
        val raw = """{"@type":"Bookmark","version":"1.0","url":"https://example.com",""" +
            """"title":"Example","notes":"a note","tags":["one","two"],""" +
            """"collectionId":"00000000-0000-0000-0000-000000000005",""" +
            """"createdAt":"2026-10-14T09:00:00.000Z","updatedAt":"2026-10-14T09:30:00.000Z"}"""
        val parsed = BookmarkSerialization.parseBookmark("b3", raw)

        assertEquals("https://example.com", parsed.url)
        assertEquals("Example", parsed.title)
        assertEquals("a note", parsed.notes)
        assertEquals(listOf("one", "two"), parsed.tags)
        assertEquals(DEFAULT_BOOKMARK_COLLECTION_ID, parsed.collectionId)
    }

    @Test
    fun anEditKeepsAFieldThisBuildDoesNotKnow() {
        val raw = """{"@type":"Bookmark","version":"1.0","url":"https://example.com",""" +
            """"title":"Kept","favicon":"data:image/png;base64,AAA"}"""
        val bookmark = BookmarkSerialization.parseBookmark("b4", raw)
        val next = BookmarkSerialization.serializeBookmark(
            bookmark.toDraft().copy(title = "Renamed"),
        )

        assertEquals("Renamed", JSONObject(next).optString("title"))
        assertEquals("data:image/png;base64,AAA", JSONObject(next).optString("favicon"))
    }

    @Test
    fun aCollectionRenameKeepsItsPlaceInTheTree() {
        val raw = BookmarkSerialization.serializeCollection("Work", "parent-1")
        val next = BookmarkSerialization.serializeCollection("Office", "parent-1", raw)
        val parsed = BookmarkSerialization.parseCollection("c1", next)

        assertEquals("Office", parsed.name)
        assertEquals("parent-1", parsed.parentId)
    }

    @Test
    fun aTopLevelCollectionOmitsTheParent() {
        val raw = BookmarkSerialization.serializeCollection("Top")
        assertFalse(JSONObject(raw).has("parentId"))
        assertNull(BookmarkSerialization.parseCollection("c2", raw).parentId)
    }

    @Test
    fun anUnreadablePayloadStillRendersAsARow() {
        val bookmark = BookmarkSerialization.parseBookmark("b5", "not json")
        assertEquals("Unreadable bookmark", bookmark.title)
        assertEquals(DEFAULT_BOOKMARK_COLLECTION_ID, bookmark.collectionId)
    }

    @Test
    fun aTagThatIsNotAStringIsDropped() {
        val raw = """{"@type":"Bookmark","url":"https://example.com","tags":["ok",{"a":1},3]}"""
        assertEquals(listOf("ok"), BookmarkSerialization.parseBookmark("b6", raw).tags)
    }

    @Test
    fun aBareHostGetsHttps() {
        assertEquals("https://example.com", BookmarkSerialization.normalizeUrl("example.com"))
        assertEquals("http://example.com", BookmarkSerialization.normalizeUrl("http://example.com"))
        assertEquals("", BookmarkSerialization.normalizeUrl("   "))
    }

    @Test
    fun onlyHttpAddressesAreValid() {
        assertTrue(BookmarkSerialization.isValidUrl("example.com/page"))
        assertTrue(BookmarkSerialization.isValidUrl("http://example.com"))
        assertFalse(BookmarkSerialization.isValidUrl("mailto:someone@example.com"))
        assertFalse(BookmarkSerialization.isValidUrl(""))
        assertFalse(BookmarkSerialization.isValidUrl("not a url"))
    }

    @Test
    fun theHostLosesItsWwwAndFallsBackToTheWholeAddress() {
        assertEquals("example.com", BookmarkSerialization.bookmarkHost("https://www.example.com/a"))
        assertEquals("mailto:x", BookmarkSerialization.bookmarkHost("mailto:x"))
    }

    @Test
    fun theDefaultCollectionSortsFirst() {
        val sorted = BookmarkSerialization.sortCollections(
            listOf(
                BookmarkCollection(id = "c-a", name = "Apples"),
                BookmarkCollection(id = DEFAULT_BOOKMARK_COLLECTION_ID, name = "Zebra"),
                BookmarkCollection(id = "c-b", name = "bananas"),
            )
        )
        assertEquals(
            listOf(DEFAULT_BOOKMARK_COLLECTION_ID, "c-a", "c-b"),
            sorted.map { it.id },
        )
    }

    private fun sortable(id: String, title: String, url: String, createdAt: String? = null) =
        Bookmark(id = id, url = url, title = title, createdAt = createdAt)

    private val sortables = listOf(
        sortable("a", "Item 10", "https://www.zeta.com/x", "2024-01-01T00:00:00Z"),
        sortable("b", "item 2", "https://alpha.org/y", "2025-01-01T00:00:00Z"),
        sortable("c", "Banana", "https://alpha.org/z"),
    )

    private fun idsBy(sort: BookmarkSort) =
        BookmarkSerialization.sortBookmarksBy(sortables, sort).map { it.id }

    @Test
    fun titlesSortNaturallyIgnoringCase() {
        assertEquals(listOf("c", "b", "a"), idsBy(BookmarkSort.TITLE_ASC))
        assertEquals(listOf("a", "b", "c"), idsBy(BookmarkSort.TITLE_DESC))
    }

    @Test
    fun aBookmarkWithNoDateSortsLastEitherWay() {
        assertEquals(listOf("b", "a", "c"), idsBy(BookmarkSort.ADDED_NEWEST))
        assertEquals(listOf("a", "b", "c"), idsBy(BookmarkSort.ADDED_OLDEST))
    }

    @Test
    fun siteSortDropsWwwAndKeepsTheDefaultOrderForTies() {
        assertEquals(listOf("b", "c", "a"), idsBy(BookmarkSort.SITE))
    }

    @Test
    fun anUnknownStoredSortFallsBackToTheDefault() {
        assertEquals(BookmarkSort.UPDATED, BookmarkSort.fromKey("nonsense"))
        assertEquals(BookmarkSort.UPDATED, BookmarkSort.fromKey(null))
        assertEquals(BookmarkSort.SITE, BookmarkSort.fromKey("site"))
    }

    @Test
    fun theMostRecentlySavedBookmarkSortsFirst() {
        val sorted = BookmarkSerialization.sortBookmarks(
            listOf(
                Bookmark(id = "b-old", url = "a", title = "A", updatedAt = "2026-01-01T00:00:00Z"),
                Bookmark(id = "b-new", url = "b", title = "B", updatedAt = "2026-06-01T00:00:00Z"),
                Bookmark(id = "b-none", url = "c", title = "C"),
            )
        )
        assertEquals(listOf("b-new", "b-old", "b-none"), sorted.map { it.id })
    }

    @Test
    fun searchReachesTheTagsAndTheNotes() {
        val bookmark = Bookmark(
            id = "b7",
            url = "https://example.com",
            title = "A page",
            notes = "about gardening",
            tags = listOf("Rust"),
        )
        assertTrue(BookmarkSerialization.bookmarkMatches(bookmark, "rust"))
        assertTrue(BookmarkSerialization.bookmarkMatches(bookmark, "garden"))
        assertTrue(BookmarkSerialization.bookmarkMatches(bookmark, "example.com"))
        assertFalse(BookmarkSerialization.bookmarkMatches(bookmark, "cooking"))
    }

    @Test
    fun theTagFieldRoundTripsThroughItsCommaSeparatedForm() {
        val tags = BookmarkSerialization.parseTagInput(" one, two ,, one ")
        assertEquals(listOf("one", "two"), tags)
        assertEquals("one, two", BookmarkSerialization.formatTagInput(tags))
    }

    @Test
    fun aToneIsStableForAnId() {
        assertEquals(
            BookmarkSerialization.collectionTone(emptyList(), DEFAULT_BOOKMARK_COLLECTION_ID),
            BookmarkSerialization.collectionTone(emptyList(), DEFAULT_BOOKMARK_COLLECTION_ID),
        )
    }

    @Test
    fun aCollectionRenameKeepsHideFromAll() {
        val stored = """{"@type":"BookmarkCollection","version":"1.0","name":"Old","hideFromAll":true}"""
        val renamed = BookmarkSerialization.serializeCollection("New", previousRaw = stored)
        assertTrue(BookmarkSerialization.parseCollection("c1", renamed).hideFromAll)
    }
}
