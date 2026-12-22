package com.sealbook.app

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.DecryptedCache
import com.sealbook.app.data.Sessions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The cache is built on Android's LruCache, which only a device has. */
@RunWith(AndroidJUnit4::class)
class DecryptedCacheTest {

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val cache = DecryptedCache<String>(maxBytes = 10) { it.length }

    @Test
    fun closingASessionEmptiesEveryCache() {
        val other = DecryptedCache<String>(maxBytes = 10) { it.length }
        cache.put("a", "one", cache.generation)
        other.put("a", "two", other.generation)
        assertEquals("one", cache.get("a"))

        Sessions.init(app)
        Sessions.close(null)

        assertNull(cache.get("a"))
        assertNull(other.get("a"))
    }

    @Test
    fun workBegunBeforeAClearIsNotKept() {
        val before = cache.generation

        DecryptedCache.clearAll()
        cache.put("a", "late", before)
        assertNull(cache.get("a"))

        cache.put("a", "new", cache.generation)
        assertEquals("new", cache.get("a"))
    }

    @Test
    fun theOldestGoWhenTheCacheIsFull() {
        listOf("a", "b", "c").forEach { cache.put(it, "1234", cache.generation) }

        assertNull(cache.get("a"))
        assertEquals("1234", cache.get("c"))
    }
}
