package com.sealbook.app

import com.sealbook.app.data.offline.MemoryOfflineStore
import com.sealbook.app.data.offline.OfflineQueue
import com.sealbook.app.data.offline.Queued
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import uniffi.sealbook_core.LocalObject
import uniffi.sealbook_core.LocalVault
import uniffi.sealbook_core.localView

class OfflineQueueViewTest {
    private val type = "application/sealbook.note+json"

    private fun obj(id: String, revision: ULong, tombstone: Boolean = false) =
        LocalObject(id, type, revision, tombstone, if (tombstone) "" else """{"title":"$id"}""")

    private val stored = LocalVault(
        version = 1u,
        latestRevision = 4uL,
        keyEpoch = 0uL,
        objects = listOf(obj("a", 1uL), obj("gone", 2uL, tombstone = true), obj("b", 3uL), obj("c", 4uL)),
    )

    private fun queue() = OfflineQueue(MemoryOfflineStore()).apply { setVault(stored, persist = false) }

    @Test
    fun withNothingQueuedTheViewIsCoresViewOfTheStoredObjectsThemselves() {
        val queue = queue()

        val view = queue.view()

        assertEquals(listOf("a", "b", "c"), view.map { it.id })
        assertEquals(localView(queue.vault, queue.outbox), view)
        // The same instances, so a whole-vault copy is not made on every listing.
        view.forEach { listed -> assertSame(queue.vault.objects.first { it.id == listed.id }, listed) }
    }

    @Test
    fun withWritesQueuedTheViewIsStillCores() = runBlocking {
        val queue = queue()
        queue.queueAll(listOf(Queued("b", type, """{"title":"B"}"""), Queued("c", type, "", tombstone = true)))

        assertEquals(localView(queue.vault, queue.outbox), queue.view())
    }
}
