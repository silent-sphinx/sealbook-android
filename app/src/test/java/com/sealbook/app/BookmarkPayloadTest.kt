package com.sealbook.app

import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.model.BOOKMARK_COLLECTION_CONTENT_TYPE
import com.sealbook.app.data.model.BOOKMARK_CONTENT_TYPE
import com.sealbook.app.data.model.DEFAULT_BOOKMARK_COLLECTION_ID
import com.sealbook.app.data.model.DEFAULT_BOOKMARK_COLLECTION_NAME
import com.sealbook.app.data.model.UNTITLED_BOOKMARK_TITLE
import com.sealbook.app.data.model.UNTITLED_COLLECTION_NAME
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.bookmarkCollectionKeys
import uniffi.sealbook_core.bookmarkKeys
import uniffi.sealbook_core.defaultBookmarkCollectionId

/**
 * The shared bookmark fixture, through the same core the CLI and the web client
 * run.
 *
 * Held to the same document as `sealbook-core/tests/bookmarks.rs` and
 * `sealbook-web/src/lib/bookmarkParity.test.ts`. The payloads are pinned byte for
 * byte: this is the only layer with no server check behind it, so a key or a
 * value that differs here differs in the plaintext and nothing but this test
 * would say so.
 */
class BookmarkPayloadTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/bookmarks.json"))
    private val now: String = fixture.getString("now")
    private val constants = fixture.getJSONObject("constants")

    private fun strings(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }

    @Test
    fun `the constants this app mirrors are core's`() {
        assertEquals(constants.getString("bookmark_content_type"), BOOKMARK_CONTENT_TYPE)
        assertEquals(
            constants.getString("collection_content_type"),
            BOOKMARK_COLLECTION_CONTENT_TYPE,
        )
        assertEquals(constants.getString("default_collection_id"), DEFAULT_BOOKMARK_COLLECTION_ID)
        assertEquals(defaultBookmarkCollectionId(), DEFAULT_BOOKMARK_COLLECTION_ID)
        assertEquals(
            constants.getString("default_collection_name"),
            DEFAULT_BOOKMARK_COLLECTION_NAME,
        )
        assertEquals(constants.getString("untitled_bookmark_title"), UNTITLED_BOOKMARK_TITLE)
        assertEquals(constants.getString("untitled_collection_name"), UNTITLED_COLLECTION_NAME)
    }

    @Test
    fun `the owned key sets are the union across every client`() {
        assertEquals(strings(constants.getJSONArray("bookmark_keys")), bookmarkKeys())
        assertEquals(strings(constants.getJSONArray("collection_keys")), bookmarkCollectionKeys())
    }

    @Test
    fun `a payload from a newer schema major is read but never written over`() {
        val refusals = fixture.getJSONArray("refusals")
        val future = """{"@type":"Bookmark","version":"2.0","url":"https://example.com"}"""
        assertFalse(BookmarkSerialization.parseBookmark("b1", future).readable)
        assertEquals(
            refusals.getJSONObject(0).getString("error"),
            refusalOf { BookmarkSerialization.serializeBookmark(BookmarkSerialization.parseBookmark("b1", future).toDraft(), now) },
        )
        assertEquals(
            refusals.getJSONObject(1).getString("error"),
            refusalOf {
                BookmarkSerialization.serializeCollection(
                    "edited",
                    null,
                    """{"@type":"BookmarkCollection","version":"3.1","name":"x"}""",
                )
            },
        )
    }

    private fun refusalOf(run: () -> Unit): String =
        try {
            run()
            "no refusal"
        } catch (_: CoreException.PayloadSchema) {
            "PayloadSchema"
        }

    /** This app has no colour picker, so a rename must not clear the web's colour. */
    @Test
    fun `a rename keeps the colour and the parent this app cannot edit`() {
        val stored = """{"@type":"BookmarkCollection","name":"Work","parentId":"p","color":"#112233","x":1}"""
        val written = JSONObject(BookmarkSerialization.serializeCollection("Renamed", "p", stored))
        assertEquals("Renamed", written.getString("name"))
        assertEquals("#112233", written.getString("color"))
        assertEquals(1, written.getInt("x"))
    }

    @Test
    fun `a bookmark with no stored title is not titled by a save`() {
        val bookmark = BookmarkSerialization.parseBookmark(
            "b2",
            """{"@type":"Bookmark","url":"https://example.com"}""",
        )
        assertEquals("https://example.com", bookmark.title)
        val written = JSONObject(BookmarkSerialization.serializeBookmark(bookmark.toDraft(), now))
        assertEquals("", written.getString("title"))
    }
}
