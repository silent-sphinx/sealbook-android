package com.sealbook.app

import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.storage.VaultSnapshotStore
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * The offline copy of the vault. Plaintext payloads rather than sealed
 * envelopes, because opening those again needs a collection key the server has
 * not released yet.
 */
class VaultSnapshotTest {

    private val objects = listOf(
        VaultObject("obj-1", "application/jscontact+json", """{"@type":"Card","name":{"full":"Ada"}}"""),
        VaultObject("obj-2", "application/sealbook.note+json", """{"@type":"Note","title":"Kept"}"""),
    )

    @Test
    fun aSnapshotRoundTrips() {
        val parsed = VaultSnapshotStore.parse(VaultSnapshotStore.serialize(objects))

        assertNotNull(parsed)
        assertEquals(listOf("obj-1", "obj-2"), parsed!!.map { it.id })
        assertEquals("application/sealbook.note+json", parsed[1].contentType)
        assertEquals("""{"@type":"Note","title":"Kept"}""", parsed[1].payload)
    }

    @Test
    fun theSealedBytesAreNotKept() {
        val stored = VaultSnapshotStore.serialize(
            listOf(objects[0].copy(ciphertext = "c2VhbGVk", paddedSize = 4096))
        )
        assertFalse("the snapshot holds plaintext, so the envelope adds nothing", stored.contains("c2VhbGVk"))

        val parsed = VaultSnapshotStore.parse(stored)!!
        assertEquals("", parsed.single().ciphertext)
        assertEquals(0L, parsed.single().paddedSize)
    }

    @Test
    fun aSnapshotFromALaterVersionIsIgnoredRatherThanHalfRead() {
        val later = JSONObject(VaultSnapshotStore.serialize(objects)).put("version", 2).toString()
        assertNull(VaultSnapshotStore.parse(later))
    }

    @Test
    fun anUnreadableSnapshotReadsAsNoSnapshot() {
        assertNull(VaultSnapshotStore.parse("not json"))
        assertNull(VaultSnapshotStore.parse("{}"))
        assertNull(VaultSnapshotStore.parse("""{"version":1}"""))
    }

    @Test
    fun aRowWithNoIdIsSkippedRatherThanFailingTheSnapshot() {
        val raw = """{"version":1,"objects":[{"contentType":"x"},{"id":"obj-9","payload":"{}"}]}"""
        val parsed = VaultSnapshotStore.parse(raw)!!
        assertEquals(listOf("obj-9"), parsed.map { it.id })
    }

    @Test
    fun anEmptyVaultIsADistinctAnswerFromNoSnapshot() {
        val parsed = VaultSnapshotStore.parse(VaultSnapshotStore.serialize(emptyList()))
        assertNotNull("an account with nothing in it still has a snapshot", parsed)
        assertTrue(parsed!!.isEmpty())
    }
}
