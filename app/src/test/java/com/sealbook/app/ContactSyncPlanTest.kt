package com.sealbook.app

import com.sealbook.app.sync.DeviceRawContact
import com.sealbook.app.sync.contactFingerprint
import com.sealbook.app.sync.planContactSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactSyncPlanTest {
    private data class Item(val id: String, val fp: String)

    private fun plan(device: List<DeviceRawContact>, vault: List<Item>) =
        planContactSync(device, vault, { it.id }, { it.fp })

    @Test
    fun emptyPhoneInsertsEverything() {
        val result = plan(emptyList(), listOf(Item("a", "1"), Item("b", "2")))
        assertEquals(listOf("a", "b"), result.inserts.map { it.id })
        assertTrue(result.updates.isEmpty())
        assertTrue(result.deletes.isEmpty())
        assertEquals(2, result.writes)
    }

    @Test
    fun unchangedContactsAreLeftAlone() {
        val device = listOf(DeviceRawContact(10, "a", "1"), DeviceRawContact(11, "b", "2"))
        val result = plan(device, listOf(Item("a", "1"), Item("b", "2")))
        assertEquals(0, result.writes)
        assertEquals(2, result.unchanged)
    }

    @Test
    fun changedContactIsUpdatedInPlace() {
        val result = plan(listOf(DeviceRawContact(10, "a", "old")), listOf(Item("a", "new")))
        assertEquals(listOf(10L to Item("a", "new")), result.updates)
        assertTrue(result.inserts.isEmpty())
        assertTrue(result.deletes.isEmpty())
    }

    @Test
    fun rowWithoutFingerprintIsRewritten() {
        val result = plan(listOf(DeviceRawContact(10, "a", null)), listOf(Item("a", "1")))
        assertEquals(listOf(10L), result.updates.map { it.first })
    }

    @Test
    fun contactGoneFromVaultIsDeleted() {
        val device = listOf(DeviceRawContact(10, "a", "1"), DeviceRawContact(11, "gone", "2"))
        val result = plan(device, listOf(Item("a", "1")))
        assertEquals(listOf(11L), result.deletes)
    }

    @Test
    fun emptyBookClearsThePhone() {
        val result = plan(listOf(DeviceRawContact(10, "a", "1")), emptyList())
        assertEquals(listOf(10L), result.deletes)
        assertEquals(1, result.writes)
    }

    @Test
    fun emptyBookOnEmptyPhoneDoesNothing() {
        assertEquals(0, plan(emptyList(), emptyList()).writes)
    }

    @Test
    fun incompleteReadKeepsMissingContacts() {
        val device = listOf(
            DeviceRawContact(10, "a", "1"),
            DeviceRawContact(11, "unread", "2"),
            DeviceRawContact(12, "a", "1"),
        )
        val result = planContactSync(device, listOf(Item("a", "1")), { it.id }, { it.fp }, keepMissing = true)
        assertEquals(listOf(12L), result.deletes)
        assertEquals(1, result.kept)
    }

    @Test
    fun incompleteEmptyReadRemovesNothing() {
        val device = listOf(DeviceRawContact(10, "a", "1"), DeviceRawContact(11, "b", "2"))
        val result = planContactSync(device, emptyList<Item>(), { it.id }, { it.fp }, keepMissing = true)
        assertEquals(0, result.writes)
        assertEquals(2, result.kept)
    }

    @Test
    fun duplicatesTombstonesAndOrphansAreDeleted() {
        val device = listOf(
            DeviceRawContact(10, "a", "1"),
            DeviceRawContact(11, "a", "1"),
            DeviceRawContact(12, "b", "2", deleted = true),
            DeviceRawContact(13, null, null),
        )
        val result = plan(device, listOf(Item("a", "1"), Item("b", "2")))
        assertEquals(setOf(11L, 12L, 13L), result.deletes.toSet())
        assertEquals(listOf("b"), result.inserts.map { it.id })
        assertEquals(1, result.unchanged)
    }

    @Test
    fun duplicateVaultIdsAreWrittenOnce() {
        val result = plan(emptyList(), listOf(Item("a", "1"), Item("a", "1")))
        assertEquals(1, result.inserts.size)
    }

    @Test
    fun fingerprintTracksPayload() {
        assertEquals(contactFingerprint("{\"a\":1}", ""), contactFingerprint("{\"a\":1}", ""))
        assertNotEquals(contactFingerprint("{\"a\":1}", ""), contactFingerprint("{\"a\":2}", ""))
        assertEquals(64, contactFingerprint("", "").length)
    }

    @Test
    fun fingerprintChangesWithTheFieldSelection() {
        assertNotEquals(contactFingerprint("{}", "EMAILS"), contactFingerprint("{}", "EMAILS,PHONES"))
    }
}
