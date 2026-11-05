package com.sealbook.app.data.repository

import com.sealbook.app.data.model.VaultObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Re-runs [map] only when the listed objects changed, so an emission that only
 * moves a flag (loading, pending count) does not re-parse the whole vault.
 * [VaultRepository] keeps the same list instance while the objects are unchanged.
 */
class ObjectsMapper<T : Any>(private val map: (List<VaultObject>) -> T) {
    private var last: List<VaultObject>? = null
    private var result: T? = null

    suspend fun of(objects: List<VaultObject>): T {
        val cached = result
        if (cached != null && objects === last) return cached
        return withContext(Dispatchers.Default) { map(objects) }.also {
            last = objects
            result = it
        }
    }
}
