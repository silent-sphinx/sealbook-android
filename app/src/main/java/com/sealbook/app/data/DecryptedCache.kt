package com.sealbook.app.data

import android.util.LruCache

/**
 * A process-wide memory cache of something decrypted, up to [maxBytes] of it.
 * [Sessions.close] empties every one, so none can be left out of a lock.
 */
class DecryptedCache<V : Any>(maxBytes: Int, private val sizeOf: (V) -> Int) {

    private val entries = object : LruCache<String, V>(maxBytes) {
        override fun sizeOf(key: String, value: V): Int = this@DecryptedCache.sizeOf(value)
    }

    /** Counts clears, so that work begun before one cannot fill the cache after it. */
    @get:Synchronized
    var generation = 0
        private set

    init {
        synchronized(all) { all += this }
    }

    fun get(key: String): V? = entries.get(key)

    /** Keeps [value], unless the cache was cleared since [startedAt], its [generation] when the work began. */
    @Synchronized
    fun put(key: String, value: V, startedAt: Int) {
        if (startedAt == generation) entries.put(key, value)
    }

    fun remove(key: String) {
        entries.remove(key)
    }

    @Synchronized
    private fun clear() {
        generation++
        entries.evictAll()
    }

    companion object {
        private val all = mutableListOf<DecryptedCache<*>>()

        fun clearAll() = synchronized(all) { all.forEach { it.clear() } }
    }
}
