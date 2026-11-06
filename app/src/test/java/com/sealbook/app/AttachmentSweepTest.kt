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

    @Test
    fun collectsNoteAndContactPhotoIds() {
        val ids = AttachmentSweep.referencedIds(
            listOf(
                obj(NOTE_CONTENT_TYPE, """{"@type":"Note","attachments":[{"id":"a"},{"id":"b"}]}"""),
                obj(JSCONTACT_CONTENT_TYPE, """{"@type":"Card","sealbook:attachments":[{"id":"c"}]}"""),
                obj(NOTE_CONTENT_TYPE, """{"@type":"Note"}"""),
            ),
        )
        assertEquals(setOf("a", "b", "c"), ids)
    }

    @Test
    fun ignoresOtherTypesAndTombstones() {
        val ids = AttachmentSweep.referencedIds(
            listOf(
                obj(TASK_CONTENT_TYPE, """{"attachments":[{"id":"task"}]}"""),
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
