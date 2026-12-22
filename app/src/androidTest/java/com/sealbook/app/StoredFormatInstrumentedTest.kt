package com.sealbook.app

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.drive.KeystoreSealing
import com.sealbook.app.data.storage.SealedStorage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

/**
 * Released builds stored everything with security-crypto, so what it wrote has to
 * open here, and what is written here has to open in it for a phone that goes
 * back to an older build.
 */
@RunWith(AndroidJUnit4::class)
class StoredFormatInstrumentedTest {

    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val dir = File(app.cacheDir, "stored-format-test")
    private val file = File(dir, "record")

    /** Longer than one 4 KB segment, so that the order and the end of the segments are covered. */
    private val long = "0123456789é".repeat(3_000)

    @Before
    fun start() {
        clean()
        dir.mkdirs()
    }

    @After
    fun clean() {
        dir.deleteRecursively()
        app.deleteSharedPreferences(PREFS)
    }

    private fun library(): SharedPreferences = EncryptedSharedPreferences.create(
        PREFS,
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        app,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private fun libraryFile(file: File): EncryptedFile = EncryptedFile.Builder(
        file,
        app,
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
    ).build()

    private fun libraryRead(file: File) = libraryFile(file).openFileInput().use { it.readBytes().decodeToString() }

    private fun libraryWrite(file: File, text: String) =
        libraryFile(file).openFileOutput().use { it.write(text.toByteArray()) }

    @Test
    fun preferencesTheLibraryWroteOpenHere() {
        library().edit()
            .putString("text", "välue")
            .putString("empty", "")
            .putString("long", long)
            .putStringSet("set", setOf("a", "", "ü"))
            .putStringSet("none", emptySet())
            .apply()

        val here = SealedStorage.preferences(app, PREFS)

        assertEquals("välue", here.getString("text", null))
        assertEquals("", here.getString("empty", null))
        assertEquals(long, here.getString("long", null))
        assertEquals(setOf("a", "", "ü"), here.getStringSet("set", null))
        // The library reads an empty set as one that was never stored.
        assertNull(here.getStringSet("none", null))
        assertTrue(here.contains("text"))
        assertFalse(here.contains("absent"))
        assertNull(here.getString("absent", null))
    }

    @Test
    fun preferencesWrittenHereOpenInTheLibrary() {
        SealedStorage.preferences(app, PREFS).edit()
            .putString("text", "välue")
            .putString("empty", "")
            .putString("long", long)
            .putStringSet("set", setOf("a", "", "ü"))
            .apply()

        val library = library()

        assertEquals("välue", library.getString("text", null))
        assertEquals("", library.getString("empty", null))
        assertEquals(long, library.getString("long", null))
        assertEquals(setOf("a", "", "ü"), library.getStringSet("set", null))
        assertEquals(setOf("text", "empty", "long", "set"), library.all.keys)
    }

    @Test
    fun aValueTheLibraryWroteIsReplacedAndRemovedHere() {
        library().edit().putString("kept", "old").putString("gone", "old").apply()

        SealedStorage.preferences(app, PREFS).edit().putString("kept", "new").remove("gone").apply()

        assertEquals(mapOf("kept" to "new"), library().all)
    }

    @Test
    fun clearingHereEmptiesTheStoreAndLeavesItUsable() {
        library().edit().putString("a", "1").putString("b", "2").apply()

        SealedStorage.preferences(app, PREFS).edit().clear().apply()
        assertEquals(emptyMap<String, Any>(), library().all)

        SealedStorage.preferences(app, PREFS).edit().putString("c", "3").apply()
        assertEquals("3", library().getString("c", null))
    }

    @Test
    fun nothingIsStoredInTheClear() {
        SealedStorage.preferences(app, PREFS).edit().putString("plain-name", "plain-value").apply()

        val raw = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.toString()
        assertFalse("plain-name" in raw)
        assertFalse("plain-value" in raw)
    }

    @Test
    fun filesTheLibraryWroteOpenHere() {
        libraryWrite(file, long)
        assertEquals(long, KeystoreSealing(app).read(file))

        file.delete()
        libraryWrite(file, "")
        assertEquals("", KeystoreSealing(app).read(file))
    }

    @Test
    fun filesWrittenHereOpenInTheLibrary() {
        KeystoreSealing(app).write(file, long)
        assertEquals(long, libraryRead(file))

        file.delete()
        KeystoreSealing(app).write(file, "")
        assertEquals("", libraryRead(file))
    }

    @Test
    fun aFileThatWasRenamedCutShortOrChangedDoesNotOpen() {
        KeystoreSealing(app).write(file, long)
        val sealed = file.readBytes()

        val renamed = File(dir, "other").apply { writeBytes(sealed) }
        assertThrows(IOException::class.java) { KeystoreSealing(app).read(renamed) }

        file.writeBytes(sealed.copyOf(sealed.size - 100))
        assertThrows(IOException::class.java) { KeystoreSealing(app).read(file) }

        file.writeBytes(sealed.copyOf().also { it[sealed.size / 2] = (it[sealed.size / 2] + 1).toByte() })
        assertThrows(IOException::class.java) { KeystoreSealing(app).read(file) }
    }

    private companion object {
        const val PREFS = "stored_format_test"
    }
}
