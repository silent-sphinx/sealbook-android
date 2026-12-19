package com.sealbook.app.data.contact

import com.sealbook.app.data.TrashRules
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.payload.kindOf
import uniffi.sealbook_core.CoreContact
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.contactMerge
import uniffi.sealbook_core.contactParse
import uniffi.sealbook_core.contactWrite
import uniffi.sealbook_core.relinkPayload
import java.time.Instant

/**
 * Joining two contact cards into one, and moving everything that pointed at
 * the second card over to the first.
 *
 * Core owns what the joined card holds and which links move; this reads the
 * vault's objects and answers the writes to queue, as [TrashRules] does. The
 * second card goes to the trash rather than being deleted, so a merge that was
 * a mistake is undone by restoring it.
 */
object ContactMerge {
    /**
     * The writes that make [dropId] part of [keepId], in the order to queue
     * them: the joined card, every other card and conversation re-pointed at
     * it, and [dropId] in the trash.
     *
     * Both must be readable cards among [objects], which holds only what is not
     * in the trash. Throws when they are not, and for a card core will not write.
     */
    fun writes(
        objects: List<VaultObject>,
        keepId: String,
        dropId: String,
        now: String = Instant.now().toString(),
    ): List<Queued> {
        require(keepId != dropId) { "A contact cannot be merged into itself." }
        val (keepObject, keep) = card(objects, keepId)
        val (dropObject, drop) = card(objects, dropId)
        val joined = contactMerge(keep, drop)
        val writes = mutableListOf(Queued(keepId, keepObject.contentType, contactWrite(joined, now)))
        for (obj in objects) {
            // A link holds the card's id, so anything without it can be skipped
            // before the payload crosses into core.
            if (obj.id == keepId || obj.id == dropId || !obj.payload.contains(dropId)) continue
            relinkPayload(obj.contentType, obj.id, obj.payload, dropId, keepId, now)
                ?.let { writes += Queued(obj.id, obj.contentType, it) }
        }
        writes += TrashRules.trashWrites(listOf(dropObject), now)
        return writes
    }

    private fun card(objects: List<VaultObject>, id: String): Pair<VaultObject, CoreContact> {
        val obj = objects.firstOrNull { it.id == id }
        require(obj != null && kindOf(obj.contentType, obj.payload) == CorePayloadKind.CONTACT) {
            "Both contacts to merge must still be in the vault and not in the trash."
        }
        val card = contactParse(id, obj.payload)
        require(card.readable) {
            "This contact was written by a newer version of the app and cannot be merged here."
        }
        return obj to card
    }
}
