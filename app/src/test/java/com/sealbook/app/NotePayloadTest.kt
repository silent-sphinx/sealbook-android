package com.sealbook.app

import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_ID
import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_NAME
import com.sealbook.app.data.model.NOTEBOOK_CONTENT_TYPE
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.UNTITLED_NOTEBOOK_NAME
import com.sealbook.app.data.model.UNTITLED_NOTE_TITLE
import com.sealbook.app.data.note.NoteSerialization
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.CoreNoteDraft
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.defaultNotebookId
import uniffi.sealbook_core.noteKeys
import uniffi.sealbook_core.noteParse
import uniffi.sealbook_core.noteWrite
import uniffi.sealbook_core.notebookKeys
import uniffi.sealbook_core.notebookNameById
import uniffi.sealbook_core.notebookParse
import uniffi.sealbook_core.notebookWrite
import uniffi.sealbook_core.resolveNotebookId

/**
 * The shared note fixture, through the same core the CLI and the web client run.
 *
 * Held to the same document as `sealbook-core/tests/notes.rs` and
 * `sealbook-web/src/lib/noteParity.test.ts`. The payloads are pinned byte for
 * byte, which they can be because core writes them for all three hosts: this is
 * the only layer with no server check behind it, so a key or a value that
 * differs here differs in the plaintext and nothing but this test would say so.
 */
class NotePayloadTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/notes.json"))
    private val now: String = fixture.getString("now")
    private val constants = fixture.getJSONObject("constants")

    private fun strings(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }

    /**
     * The fixture's draft, as the record core takes. Read field by field rather
     * than through a JSON mapper, because the point is that this app's idea of a
     * draft and the fixture's are the same one.
     */
    private fun draftOf(json: JSONObject): CoreNoteDraft = CoreNoteDraft(
        title = json.getString("title"),
        body = json.getString("body"),
        notebookId = json.getString("notebook_id"),
        parentId = json.optStringOrNull("parent_id"),
        attachments = attachmentsOf(json.optJSONArray("attachments")),
        createdAt = json.optStringOrNull("created_at"),
        pinned = if (json.has("pinned")) json.getBoolean("pinned") else null,
        raw = json.optStringOrNull("raw"),
    )

    private fun attachmentsOf(array: JSONArray?): List<CoreNoteAttachment> =
        (0 until (array?.length() ?: 0)).map { index ->
            val entry = array!!.getJSONObject(index)
            CoreNoteAttachment(
                id = entry.getString("id"),
                filename = entry.getString("filename"),
                mimeType = entry.getString("mime_type"),
                byteSize = entry.getLong("byte_size").toULong(),
                width = entry.optUIntOrNull("width"),
                height = entry.optUIntOrNull("height"),
                adk = entry.getString("adk"),
                contentHash = entry.getString("content_hash"),
                chunkSize = entry.getInt("chunk_size").toUInt(),
                chunkCount = entry.getInt("chunk_count").toUInt(),
                displayWidth = entry.optUIntOrNull("display_width"),
                thumbnail = entry.optStringOrNull("thumbnail"),
                extra = entry.getString("extra"),
            )
        }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.optUIntOrNull(key: String): UInt? =
        if (has(key) && !isNull(key)) getInt(key).toUInt() else null

    @Test
    fun `the constants this app mirrors are core's`() {
        assertEquals(constants.getString("note_content_type"), NOTE_CONTENT_TYPE)
        assertEquals(constants.getString("notebook_content_type"), NOTEBOOK_CONTENT_TYPE)
        assertEquals(constants.getString("default_notebook_id"), DEFAULT_NOTEBOOK_ID)
        assertEquals(defaultNotebookId(), DEFAULT_NOTEBOOK_ID)
        assertEquals(constants.getString("default_notebook_name"), DEFAULT_NOTEBOOK_NAME)
        assertEquals(constants.getString("untitled_note_title"), UNTITLED_NOTE_TITLE)
        assertEquals(constants.getString("untitled_notebook_name"), UNTITLED_NOTEBOOK_NAME)
    }

    @Test
    fun `the owned key sets are the union across every client`() {
        assertEquals(strings(constants.getJSONArray("note_keys")), noteKeys())
        assertEquals(strings(constants.getJSONArray("notebook_keys")), notebookKeys())
    }

    @Test
    fun `every note payload has the one spelling the fixture holds`() {
        val writes = fixture.getJSONArray("writes")
        for (index in 0 until writes.length()) {
            val write = writes.getJSONObject(index)
            val case = write.getString("case")
            assertEquals(
                case,
                write.getString("payload"),
                noteWrite(draftOf(write.getJSONObject("draft")), now),
            )
        }
    }

    @Test
    fun `every note payload reads back as the record the fixture holds`() {
        val parses = fixture.getJSONArray("parses")
        for (index in 0 until parses.length()) {
            val parse = parses.getJSONObject(index)
            val case = parse.getString("case")
            val expected = parse.getJSONObject("note")
            val note = noteParse(parse.getString("id"), parse.getString("raw"))

            assertEquals(case, expected.getString("title"), note.title)
            assertEquals(case, expected.getString("body"), note.body)
            assertEquals(case, expected.getString("notebook_id"), note.notebookId)
            assertEquals(case, expected.optStringOrNull("parent_id"), note.parentId)
            assertEquals(case, expected.optStringOrNull("created_at"), note.createdAt)
            assertEquals(case, expected.optStringOrNull("updated_at"), note.updatedAt)
            assertEquals(case, expected.getBoolean("readable"), note.readable)
            assertEquals(
                case,
                attachmentsOf(expected.optJSONArray("attachments")),
                note.attachments,
            )
        }
    }

    @Test
    fun `every notebook payload has the one spelling the fixture holds`() {
        val writes = fixture.getJSONArray("notebook_writes")
        for (index in 0 until writes.length()) {
            val write = writes.getJSONObject(index)
            assertEquals(
                write.getString("case"),
                write.getString("payload"),
                notebookWrite(write.getString("name"), write.optStringOrNull("previous")),
            )
        }
    }

    @Test
    fun `every notebook reads back as the record the fixture holds`() {
        val parses = fixture.getJSONArray("notebook_parses")
        for (index in 0 until parses.length()) {
            val parse = parses.getJSONObject(index)
            val case = parse.getString("case")
            val expected = parse.getJSONObject("notebook")
            val notebook = notebookParse(parse.getString("id"), parse.getString("raw"))
            assertEquals(case, expected.getString("name"), notebook.name)
            assertEquals(case, expected.getBoolean("readable"), notebook.readable)
        }
    }

    /**
     * The one refusal this layer has. Before core owned the version check all
     * three clients carried a copy of it and none of them called it.
     */
    @Test
    fun `a payload from a newer schema major is read but never written over`() {
        val refusals = fixture.getJSONArray("refusals")
        val future = """{"@type":"Note","version":"2.0","title":"future"}"""

        val note = noteParse("n1", future)
        assertEquals("future", note.title)
        assertFalse(note.readable)

        assertEquals(
            refusals.getJSONObject(0).getString("error"),
            refusalOf { noteWrite(draft(raw = future), now) },
        )
        assertEquals(
            refusals.getJSONObject(1).getString("error"),
            refusalOf {
                notebookWrite("edited", """{"@type":"Notebook","version":"3.1","name":"x"}""")
            },
        )
    }

    private fun draft(raw: String? = null, pinned: Boolean? = null) = CoreNoteDraft(
        title = "t",
        body = "b",
        notebookId = DEFAULT_NOTEBOOK_ID,
        parentId = null,
        attachments = emptyList(),
        createdAt = null,
        pinned = pinned,
        raw = raw,
    )

    private fun refusalOf(run: () -> Unit): String =
        try {
            run()
            "no refusal"
        } catch (_: CoreException.PayloadSchema) {
            "PayloadSchema"
        }

    /**
     * This app's own half of the agreement: unlike the web client it does manage
     * pinning, so it writes the key rather than leaving it as stored, and unlike
     * either of the others it cannot open an attachment, so the photo references
     * have to ride through a save unread.
     */
    @Test
    fun `this app writes pinning and carries photos it cannot open`() {
        val stored = fixture.getJSONArray("parses").getJSONObject(0).getString("raw")
        val note = NoteSerialization.parseNote("n1", stored)
        assertEquals(1, note.attachments.size)
        assertTrue(note.pinned)

        val written = JSONObject(
            NoteSerialization.serializeNote(note.toDraft().copy(pinned = false, title = "new"), now),
        )
        assertEquals("new", written.getString("title"))
        assertFalse(written.getBoolean("pinned"))
        // Carried whole, including the key inside the entry that core does not
        // name and this app has no view of at all.
        val entry = written.getJSONArray("attachments").getJSONObject(0)
        assertEquals(480, entry.getInt("displayWidth"))
        assertEquals("also from a later build", entry.getString("caption"))
        assertEquals("a later build", written.getJSONObject("somethingNewer").getString("from"))
    }

    @Test
    fun `a blank notebook resolves to the one every account has`() {
        assertEquals(DEFAULT_NOTEBOOK_ID, resolveNotebookId(null))
        assertEquals(DEFAULT_NOTEBOOK_ID, resolveNotebookId("   "))
        assertEquals("n1", resolveNotebookId("  n1  "))
    }

    @Test
    fun `a note whose notebook is gone is shown under the default notebook's name`() {
        val notebooks = listOf(notebookParse(DEFAULT_NOTEBOOK_ID, """{"name":"Mine"}"""))
        assertEquals("Mine", notebookNameById(notebooks, null))
        assertEquals(DEFAULT_NOTEBOOK_NAME, notebookNameById(notebooks, "gone"))
    }
}
