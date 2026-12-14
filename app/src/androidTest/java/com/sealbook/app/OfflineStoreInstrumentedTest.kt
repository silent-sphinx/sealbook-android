package com.sealbook.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.offline.OfflineStore
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/** The sealed snapshot goes through the Keystore-backed file, which a JVM test cannot reach. */
@RunWith(AndroidJUnit4::class)
class OfflineStoreInstrumentedTest {

    private val store = OfflineStore(InstrumentationRegistry.getInstrumentation().targetContext)

    @Before
    @After
    fun clear() = store.clear()

    @Test
    fun aStreamedSnapshotReadsBack() {
        // Larger than the encrypted file's 4 KB segments, so it spans many of them.
        val bytes = ByteArray(3 * 1024 * 1024) { (it % 251).toByte() }

        store.saveSealed { it.write(bytes) }

        assertArrayEquals(bytes, store.readSealed { it.readBytes() })
    }

    @Test
    fun aWriteThatFailsKeepsThePreviousSnapshot() {
        store.saveSealed { it.write("first".toByteArray()) }

        try {
            store.saveSealed {
                it.write("partial".toByteArray())
                throw IOException("interrupted")
            }
        } catch (_: IOException) {
        }

        assertEquals("first", store.readSealed { it.readBytes().toString(Charsets.UTF_8) })
    }

    @Test
    fun noSnapshotReadsAsNone() {
        assertNull(store.readSealed { it.readBytes() })
    }
}
