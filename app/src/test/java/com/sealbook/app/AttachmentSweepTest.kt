package com.sealbook.app

import com.sealbook.app.data.api.AttachmentSweep
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.TASK_CONTENT_TYPE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.sealbook_core.LocalObject

class AttachmentSweepTest {

    private fun obj(contentType: String, payload: String, tombstone: Boolean = false) =
        LocalObject(id = "o-${payload.hashCode()}", contentType = contentType, revision = 1uL, tombstone = tombstone, payload = payload)

    private val first = "00000000-0000-4000-8000-000000000001"
    private val second = "00000000-0000-4000-8000-000000000002"
    private val third = "00000000-0000-4000-8000-000000000003"

    @Test
    fun collectsNoteAndContactPhotoIds() {
        val ids = AttachmentSweep.referencedIds(
            listOf(
                obj(NOTE_CONTENT_TYPE, """{"@type":"Note","attachments":[{"id":"$first"},{"id":"$second"}]}"""),
                obj(JSCONTACT_CONTENT_TYPE, """{"@type":"Card","sealbook:attachments":[{"id":"$third"}]}"""),
                obj(NOTE_CONTENT_TYPE, """{"@type":"Note"}"""),
            ),
        )
        assertEquals(setOf(first, second, third), ids)
    }

    @Test
    fun aRecordInAnUnknownKindCounts() {
        val ids = AttachmentSweep.referencedIds(
            listOf(obj("application/sealbook.future+json", """{"file":{"id":"$first","adk":"k"}}""")),
        )
        assertEquals(setOf(first), ids)
    }

    @Test
    fun ignoresOtherListsAndTombstones() {
        val ids = AttachmentSweep.referencedIds(
            listOf(
                obj(TASK_CONTENT_TYPE, """{"attachments":[{"id":"$first"}]}"""),
                obj(NOTE_CONTENT_TYPE, "", tombstone = true),
            ),
        )
        assertEquals(emptySet<String>(), ids)
    }

    @Test
    fun anUnparseableNoteSkipsTheSweep() {
        assertNull(AttachmentSweep.referencedIds(listOf(obj(NOTE_CONTENT_TYPE, "not json"))))
    }
}
