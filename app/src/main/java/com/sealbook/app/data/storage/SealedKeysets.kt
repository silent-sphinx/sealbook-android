package com.sealbook.app.data.storage

import android.content.SharedPreferences
import com.google.crypto.tink.Aead
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.Parameters
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.daead.DeterministicAeadConfig
import com.google.crypto.tink.integration.android.AndroidKeystore
import com.google.crypto.tink.integration.android.AndroidKeystoreAesGcm
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * The keys that seal the stores, each set sealed in turn by a Keystore key that
 * never leaves the phone.
 *
 * Tink's own AndroidKeysetManager is not used because it stores a new set
 * unsealed when the Keystore fails. Here that is an error.
 */
internal object SealedKeysets {

    /** Named by security-crypto, which made it on every phone that ran a release up to 3.1.0. */
    private const val MASTER_KEY = "_androidx_security_master_key_"

    private val NO_ASSOCIATED_DATA = ByteArray(0)

    init {
        AeadConfig.register()
        DeterministicAeadConfig.register()
        StreamingAeadConfig.register()
    }

    /**
     * The set kept in [prefs] as [name], made from [parameters] on first use.
     * The caller must not run two at once, or both could make one.
     */
    fun open(prefs: SharedPreferences, name: String, parameters: Parameters): KeysetHandle {
        val masterKey = masterKey()
        val stored = prefs.getString(name, null)?.hexToByteArray()
            ?: return KeysetHandle.generateNew(parameters).also { store(prefs, name, it, masterKey) }
        return try {
            TinkProtoKeysetFormat.parseEncryptedKeyset(stored, masterKey, NO_ASSOCIATED_DATA)
        } catch (error: GeneralSecurityException) {
            val unsealed = parseUnsealed(stored) ?: throw error
            store(prefs, name, unsealed, masterKey)
            unsealed
        }
    }

    private fun masterKey(): Aead {
        if (!AndroidKeystore.hasKey(MASTER_KEY)) AndroidKeystore.generateNewAes256GcmKey(MASTER_KEY)
        return AndroidKeystoreAesGcm(MASTER_KEY)
    }

    /** A set an earlier build stored unsealed because the Keystore failed at the time. */
    private fun parseUnsealed(stored: ByteArray): KeysetHandle? = try {
        TinkProtoKeysetFormat.parseKeyset(stored, InsecureSecretKeyAccess.get())
    } catch (_: GeneralSecurityException) {
        null
    }

    private fun store(prefs: SharedPreferences, name: String, keys: KeysetHandle, masterKey: Aead) {
        val sealed = TinkProtoKeysetFormat.serializeEncryptedKeyset(keys, masterKey, NO_ASSOCIATED_DATA)
        // Nothing may be sealed under keys that did not reach the disk.
        if (!prefs.edit().putString(name, sealed.toHexString()).commit()) throw IOException("could not store $name")
    }
}
