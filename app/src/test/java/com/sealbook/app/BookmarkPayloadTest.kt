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
import uniffi.sealbook_core.CoreBookmarkCollection
import uniffi.sealbook_core.CoreBookmarkCollectionDraft
import uniffi.sealbook_core.CoreBookmarkDraft
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.bookmarkCollectionKeys
import uniffi.sealbook_core.bookmarkCollectionParse
import uniffi.sealbook_core.bookmarkCollectionTone
import uniffi.sealbook_core.bookmarkCollectionWrite
import uniffi.sealbook_core.bookmarkKeys
import uniffi.sealbook_core.bookmarkParse
import uniffi.sealbook_core.bookmarkWrite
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

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun draftOf(json: JSONObject) = CoreBookmarkDraft(
        url = json.getString("url"),
        title = json.getString("title"),
        notes = json.getString("notes"),
        tags = strings(json.getJSONArray("tags")),
        collectionId = json.getString("collection_id"),
        createdAt = json.optStringOrNull("created_at"),
        raw = json.optStringOrNull("raw"),
    )

    private fun collectionDraftOf(json: JSONObject) = CoreBookmarkCollectionDraft(
        name = json.getString("name"),
        parentId = json.optStringOrNull("parent_id"),
        color = json.optStringOrNull("color"),
        raw = json.optStringOrNull("raw"),
    )

    private fun collectionOf(json: JSONObject) = CoreBookmarkCollection(
        id = json.getString("id"),
        name = json.getString("name"),
        parentId = json.optStringOrNull("parent_id"),
        color = json.optStringOrNull("color"),
        readable = json.getBoolean("readable"),
        raw = json.getString("raw"),
    )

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
    fun `every bookmark payload has the one spelling the fixture holds`() {
        val writes = fixture.getJSONArray("writes")
        for (index in 0 until writes.length()) {
            val write = writes.getJSONObject(index)
            assertEquals(
                write.getString("case"),
                write.getString("payload"),
                bookmarkWrite(draftOf(write.getJSONObject("draft")), now),
            )
        }
    }

    @Test
    fun `every bookmark reads back as the record the fixture holds`() {
        val parses = fixture.getJSONArray("parses")
        for (index in 0 until parses.length()) {
            val parse = parses.getJSONObject(index)
            val case = parse.getString("case")
            val expected = parse.getJSONObject("bookmark")
            val bookmark = bookmarkParse(parse.getString("id"), parse.getString("raw"))

            assertEquals(case, expected.getString("url"), bookmark.url)
            assertEquals(case, expected.getString("title"), bookmark.title)
            assertEquals(case, expected.getBoolean("derived_title"), bookmark.derivedTitle)
            assertEquals(case, expected.getString("notes"), bookmark.notes)
            assertEquals(case, strings(expected.getJSONArray("tags")), bookmark.tags)
            assertEquals(case, expected.getString("collection_id"), bookmark.collectionId)
            assertEquals(case, expected.optStringOrNull("created_at"), bookmark.createdAt)
            assertEquals(case, expected.optStringOrNull("updated_at"), bookmark.updatedAt)
            assertEquals(case, expected.getBoolean("readable"), bookmark.readable)
        }
    }

    @Test
    fun `every collection payload has the one spelling the fixture holds`() {
        val writes = fixture.getJSONArray("collection_writes")
        for (index in 0 until writes.length()) {
            val write = writes.getJSONObject(index)
            assertEquals(
                write.getString("case"),
                write.getString("payload"),
                bookmarkCollectionWrite(collectionDraftOf(write.getJSONObject("draft"))),
            )
        }
    }

    @Test
    fun `every collection reads back as the record the fixture holds`() {
        val parses = fixture.getJSONArray("collection_parses")
        for (index in 0 until parses.length()) {
            val parse = parses.getJSONObject(index)
            assertEquals(
                parse.getString("case"),
                collectionOf(parse.getJSONObject("collection")),
                bookmarkCollectionParse(parse.getString("id"), parse.getString("raw")),
            )
        }
    }

    @Test
    fun `every collection resolves to the colour the fixture holds`() {
        val tones = fixture.getJSONArray("tones")
        for (index in 0 until tones.length()) {
            val tone = tones.getJSONObject(index)
            val collections = (0 until tone.getJSONArray("collections").length()).map {
                collectionOf(tone.getJSONArray("collections").getJSONObject(it))
            }
            val id = tone.getString("id")
            val hex = tone.getString("tone")
            assertEquals(tone.getString("case"), hex, bookmarkCollectionTone(collections, id))
            assertEquals(
                tone.getString("case"),
                0xFF000000 or hex.removePrefix("#").toLong(16),
                BookmarkSerialization.collectionTone(
                    collections.map { BookmarkSerialization.parseCollection(it.id, it.raw) },
                    id,
                ),
            )
        }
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
