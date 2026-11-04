package com.sealbook.app

import com.sealbook.app.data.bookmark.BookmarkExport
import com.sealbook.app.data.model.Bookmark
import com.sealbook.app.data.model.BookmarkCollection
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BookmarkExportTest {

    private val collections = listOf(
        BookmarkCollection(id = "c1", name = "Reading", color = "#7aa2f7"),
        BookmarkCollection(id = "c2", name = "Later", parentId = "c1"),
    )

    @Test
    fun anExportReadsBackIntoTheTargetCollection() {
        val bookmarks = listOf(
            Bookmark(id = "a", url = "https://a.example", title = "A", notes = "n", tags = listOf("x"), collectionId = "c2", createdAt = "2026-01-01T00:00:00Z"),
            Bookmark(id = "b", url = "https://b.example", title = "B", collectionId = "gone"),
        )
        val file = BookmarkExport.write(bookmarks, collections, "2026-11-04T00:00:00Z")
        val json = JSONObject(file)
        assertEquals("sealbook-bookmark-export", json.getString("@type"))
        assertEquals("Later", json.getJSONArray("bookmarks").getJSONObject(0).getString("collectionName"))
        assertEquals("Default Collection", json.getJSONArray("bookmarks").getJSONObject(1).getString("collectionName"))
        assertEquals("c1", json.getJSONArray("collections").getJSONObject(1).getString("parentId"))

        val read = BookmarkExport.read(file, "target")
        assertEquals(0, read.skipped)
        assertEquals(listOf("target", "target"), read.bookmarks.map { it.collectionId })
        val first = read.bookmarks.first()
        assertEquals(listOf("x"), first.tags)
        assertEquals("n", first.notes)
        assertEquals("2026-01-01T00:00:00Z", first.createdAt)
        assertNull(read.bookmarks[1].createdAt)
    }

    @Test
    fun aBareArrayIsReadAndEntriesWithoutUrlOrTitleAreSkipped() {
        val read = BookmarkExport.read(
            """[{"url":" https://c.example "},{"title":""},42,{"title":"Only a title","tags":["t",1]}]""",
            "c1",
        )
        assertEquals(2, read.skipped)
        assertEquals("https://c.example", read.bookmarks[0].title)
        assertEquals("", read.bookmarks[1].url)
        assertEquals(listOf("t"), read.bookmarks[1].tags)
    }

    @Test
    fun anotherObjectShapeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { BookmarkExport.read("""{"items":[]}""", "c1") }
        assertThrows(IllegalArgumentException::class.java) { BookmarkExport.read("not json", "c1") }
    }
}
