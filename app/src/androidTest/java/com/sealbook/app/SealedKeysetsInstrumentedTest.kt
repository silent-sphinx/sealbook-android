package com.sealbook.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.Parameters
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.google.crypto.tink.daead.PredefinedDeterministicAeadParameters
import com.sealbook.app.data.storage.SealedStorage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import javax.crypto.KeyGenerator

@RunWith(AndroidJUnit4::class)
class SealedKeysetsInstrumentedTest {

    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val raw get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Before
    @After
    fun clean() {
        app.deleteSharedPreferences(PREFS)
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /** Puts a key there that is present and cannot encrypt, as a Keystore that is failing looks from here. */
    private fun breakTheMasterKey() {
        keyStore().deleteEntry(MASTER_KEY)
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(MASTER_KEY, KeyProperties.PURPOSE_SIGN).build())
            generateKey()
        }
    }

    private fun storeUnsealed(name: String, parameters: Parameters): String {
        val keys = KeysetHandle.generateNew(parameters)
        val unsealed = TinkProtoKeysetFormat.serializeKeyset(keys, InsecureSecretKeyAccess.get()).toHexString()
        assertTrue(raw.edit().putString(name, unsealed).commit())
        return unsealed
    }

    @Test
    fun aKeystoreThatFailsStoresNoKeys() {
        breakTheMasterKey()
        try {
            assertThrows(Exception::class.java) { SealedStorage.preferences(app, PREFS) }

            assertEquals(emptyMap<String, Any>(), raw.all)
        } finally {
            keyStore().deleteEntry(MASTER_KEY)
        }
    }

    @Test
    fun aKeystoreThatFailsLeavesWhatIsStored() {
        SealedStorage.preferences(app, PREFS).edit().putString("name", "value").apply()
        val before = raw.all.toMap()
        breakTheMasterKey()
        try {
            assertThrows(Exception::class.java) { SealedStorage.preferences(app, PREFS) }

            assertEquals(before, raw.all)
        } finally {
            keyStore().deleteEntry(MASTER_KEY)
        }
    }

    @Test
    fun keysAnEarlierBuildStoredUnsealedAreSealed() {
        // Registers what the library needs to use them.
        SealedStorage.preferences(app, "$PREFS-other")
        app.deleteSharedPreferences("$PREFS-other")
        val unsealed = listOf(
            storeUnsealed(NAME_KEYS, PredefinedDeterministicAeadParameters.AES256_SIV),
            storeUnsealed(VALUE_KEYS, PredefinedAeadParameters.AES256_GCM),
        )
        val library = EncryptedSharedPreferences.create(
            PREFS,
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            app,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        library.edit().putString("name", "value").apply()

        assertEquals("value", SealedStorage.preferences(app, PREFS).getString("name", null))

        listOf(NAME_KEYS, VALUE_KEYS).forEachIndexed { index, name ->
            val stored = raw.getString(name, null)
            assertNotNull(stored)
            assertTrue("$name is still unsealed", stored != unsealed[index])
            assertThrows(GeneralSecurityException::class.java) {
                TinkProtoKeysetFormat.parseKeyset(stored!!.hexToByteArray(), InsecureSecretKeyAccess.get())
            }
        }
        assertEquals("value", SealedStorage.preferences(app, PREFS).getString("name", null))
    }

    @Test
    fun openingAStoreForTheFirstTimeOnSeveralThreadsMakesOneSetOfKeys() {
        val threads = Executors.newFixedThreadPool(THREADS)
        try {
            repeat(5) {
                clean()
                val start = CyclicBarrier(THREADS)
                threads.invokeAll(
                    List(THREADS) { n ->
                        Callable {
                            start.await()
                            SealedStorage.preferences(app, PREFS).edit().putString("$n", "$n").apply()
                        }
                    },
                ).forEach { it.get() }

                val store = SealedStorage.preferences(app, PREFS)
                assertEquals(List(THREADS) { "$it" }, List(THREADS) { n -> store.getString("$n", null) })
            }
        } finally {
            threads.shutdownNow()
        }
    }

    private companion object {
        const val PREFS = "sealed_keysets_test"
        const val MASTER_KEY = "_androidx_security_master_key_"
        const val NAME_KEYS = "__androidx_security_crypto_encrypted_prefs_key_keyset__"
        const val VALUE_KEYS = "__androidx_security_crypto_encrypted_prefs_value_keyset__"
        const val THREADS = 6
    }
}
