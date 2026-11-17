package com.sealbook.app

import com.sealbook.app.data.bookmark.BookmarkExport
import com.sealbook.app.data.model.Bookmark
import com.sealbook.app.data.model.BookmarkCollection
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import uniffi.sealbook_core.CoreBookmarkImportOptions
import uniffi.sealbook_core.CoreFolderAction
import uniffi.sealbook_core.bookmarkImportWithFolder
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

    @Test
    fun aBrowsersHtmlExportIsReadIntoTheTargetCollection() {
        val html = """
            <!DOCTYPE NETSCAPE-Bookmark-file-1>
            <TITLE>Bookmarks</TITLE>
            <H1>Bookmarks</H1>
            <DL><p>
                <DT><H3>Reading</H3>
                <DL><p>
                    <DT><A HREF="https://example.com/a" ADD_DATE="1700000000" TAGS="rust,wasm">Example A</A>
                    <DT><A HREF="javascript:alert(1)">Bookmarklet</A>
                </DL><p>
                <DT><A HREF="https://example.org/">Top level</A>
            </DL><p>
        """.trimIndent()
        val read = BookmarkExport.read(html, "target")
        assertEquals(1, read.skipped)
        assertEquals(listOf("https://example.com/a", "https://example.org/"), read.bookmarks.map { it.url })
        assertEquals(listOf("target", "target"), read.bookmarks.map { it.collectionId })
        assertEquals(listOf("rust", "wasm"), read.bookmarks[0].tags)
        assertEquals("Example A", read.bookmarks[0].title)
    }

    private val folderFile = """
        <!DOCTYPE NETSCAPE-Bookmark-file-1>
        <DL><p>
            <DT><H3>Reading</H3>
            <DL><p>
                <DT><A HREF="https://example.com/a">A</A>
            </DL><p>
            <DT><A HREF="https://example.org/">Top</A>
        </DL><p>
    """.trimIndent()

    private val twoFolders = """
        <!DOCTYPE NETSCAPE-Bookmark-file-1>
        <DL><p>
            <DT><H3>Reading</H3>
            <DL><p>
                <DT><H3>Deep</H3>
                <DL><p><DT><A HREF="https://example.com/a">A</A></DL><p>
                <DT><A HREF="https://example.com/b">B</A>
            </DL><p>
            <DT><H3>Work</H3>
            <DL><p><DT><A HREF="https://example.com/c">C</A></DL><p>
        </DL><p>
    """.trimIndent()

    private fun depth(depth: UInt) = CoreBookmarkImportOptions(depth = depth, rules = emptyList())

    @Test
    fun atDepthZeroEverythingGoesInTheTarget() {
        val plan = BookmarkExport.plan(BookmarkExport.read(folderFile, "x"), emptyList(), "target", BookmarkExport.NO_FOLDERS)
        assertEquals(emptyList<BookmarkExport.NewCollection>(), plan.collections)
        assertEquals(listOf("target", "target"), plan.bookmarks.map { it.collectionId })
    }

    @Test
    fun everyFolderBecomesACollectionNestedUnderTheTarget() {
        val plan = BookmarkExport.plan(BookmarkExport.read(folderFile, "x"), emptyList(), "target", depth(UInt.MAX_VALUE))
        assertEquals(1, plan.collections.size)
        assertEquals("Reading", plan.collections[0].name)
        assertEquals("target", plan.collections[0].parentId)
        assertEquals(listOf(plan.collections[0].id, "target"), plan.bookmarks.map { it.collectionId })
    }

    @Test
    fun aCollectionForEachTopLevelFolderMergesWhatIsDeeper() {
        val read = BookmarkExport.read(twoFolders, "x")
        val plan = BookmarkExport.plan(read, emptyList(), "target", depth(1u))
        assertEquals(listOf("Reading", "Work"), plan.collections.map { it.name })
        assertEquals(
            listOf(plan.collections[0].id, plan.collections[0].id, plan.collections[1].id),
            plan.bookmarks.map { it.collectionId },
        )
        val folders = BookmarkExport.folders(read, depth(1u))
        assertEquals(listOf("Reading", "Deep", "Work"), folders.map { it.path.last() })
        assertTrue(folders[1].action is CoreFolderAction.Merge)
    }

    @Test
    fun aRuleRenamesSkipsOrFilesAFolderInAnExistingCollection() {
        val read = BookmarkExport.read(twoFolders, "x")
        var options = depth(1u)
        options = bookmarkImportWithFolder(options, listOf("Reading"), CoreFolderAction.Collection("Later"))
        options = bookmarkImportWithFolder(options, listOf("Reading", "Deep"), CoreFolderAction.Skip)
        options = bookmarkImportWithFolder(options, listOf("Work"), CoreFolderAction.Existing("mine"))
        val plan = BookmarkExport.plan(read, emptyList(), "target", options)
        assertEquals(1, plan.excluded)
        assertEquals(listOf("Later"), plan.collections.map { it.name })
        assertEquals(listOf(plan.collections[0].id, "mine"), plan.bookmarks.map { it.collectionId })
        assertTrue(BookmarkExport.folders(read, options)[1].excluded)
    }

    @Test
    fun aFolderThatAlreadyExistsIsReused() {
        val existing = listOf(BookmarkCollection(id = "r", name = "reading", parentId = "target"))
        val plan = BookmarkExport.plan(BookmarkExport.read(folderFile, "x"), existing, "target", depth(UInt.MAX_VALUE))
        assertEquals(emptyList<BookmarkExport.NewCollection>(), plan.collections)
        assertEquals("r", plan.bookmarks[0].collectionId)
    }
}
