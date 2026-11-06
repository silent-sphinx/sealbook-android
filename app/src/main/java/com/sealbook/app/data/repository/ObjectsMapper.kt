package com.sealbook.app.data.repository

import com.sealbook.app.data.model.VaultObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** One mapping's last input and output, held by [VaultRepository] so it outlives a screen. */
class MapperSlot {
    class Mapped(val objects: List<VaultObject>, val result: Any)

    @Volatile
    var last: Mapped? = null
}

/**
 * Re-runs [map] only when the listed objects changed, so an emission that only
 * moves a flag (loading, pending count) does not re-parse the whole vault.
 * [VaultRepository] keeps the same list instance while the objects are unchanged,
 * and holds [slot], so a screen rebuilt on a tab switch reuses the last result.
 */
class ObjectsMapper<T : Any>(
    private val slot: MapperSlot,
    private val map: (List<VaultObject>) -> T,
) {
    @Suppress("UNCHECKED_CAST")
    suspend fun of(objects: List<VaultObject>): T {
        slot.last?.let { if (it.objects === objects) return it.result as T }
        return withContext(Dispatchers.Default) { map(objects) }.also {
            slot.last = MapperSlot.Mapped(objects, it)
        }
    }
}

/**
 * Parsed objects keyed by kind and id, reused while the payload is unchanged,
 * so a write re-parses only what it touched rather than the whole vault.
 */
class ParseMemo {
    private class Parsed(val payload: String, val ciphertext: String, val value: Any)

    private val entries = ConcurrentHashMap<String, Parsed>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> of(tag: String, obj: VaultObject, parse: (VaultObject) -> T): T {
        val key = "$tag\u0000${obj.id}"
        val hit = entries[key]
        if (hit != null && hit.payload == obj.payload && hit.ciphertext == obj.ciphertext) {
            return hit.value as T
        }
        return parse(obj).also { entries[key] = Parsed(obj.payload, obj.ciphertext, it) }
    }

    /** Drops entries for objects no longer listed, so a deleted object's parse is not kept. */
    fun retain(objects: List<VaultObject>) {
        val ids = objects.mapTo(HashSet(objects.size)) { it.id }
        entries.keys.removeIf { it.substringAfter('\u0000') !in ids }
    }
}
