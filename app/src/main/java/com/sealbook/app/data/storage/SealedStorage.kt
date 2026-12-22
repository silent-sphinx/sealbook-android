package com.sealbook.app.data.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import com.google.crypto.tink.Aead
import com.google.crypto.tink.DeterministicAead
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.google.crypto.tink.daead.PredefinedDeterministicAeadParameters
import com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters
import java.io.File
import javax.crypto.AEADBadTagException

/**
 * Opens what this app keeps encrypted under its Keystore key.
 *
 * That key never leaves the phone, so files put back by a backup or a transfer
 * arrive without it and can never be read again. They are dropped and started
 * empty, which reads as signed out, where failing would stop the app opening.
 */
object SealedStorage {
    private const val TAG = "SealedStorage"

    private const val FILE_KEYSET_PREFS = "__androidx_security_crypto_encrypted_file_pref__"
    private const val FILE_KEYS = "__androidx_security_crypto_encrypted_file_keyset__"

    @Synchronized
    fun preferences(context: Context, name: String): SealedPreferences = freshIfUnreadable(context, name) { prefs ->
        SealedPreferences(
            name,
            prefs,
            SealedKeysets.open(prefs, SealedPreferences.NAME_KEYS, PredefinedDeterministicAeadParameters.AES256_SIV)
                .getPrimitive(RegistryConfiguration.get(), DeterministicAead::class.java),
            SealedKeysets.open(prefs, SealedPreferences.VALUE_KEYS, PredefinedAeadParameters.AES256_GCM)
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java),
        )
    }

    /** Every file shares one keyset, so once that is dropped the files written under it stay unreadable. */
    @Synchronized
    fun file(context: Context, file: File): SealedFile = freshIfUnreadable(context, FILE_KEYSET_PREFS) { prefs ->
        SealedFile(
            file,
            SealedKeysets.open(prefs, FILE_KEYS, PredefinedStreamingAeadParameters.AES256_GCM_HKDF_4KB)
                .getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java),
        )
    }

    /**
     * Only a failed authentication tag proves the key is the wrong one. Any other
     * failure can be the Keystore's and pass, so it is raised with the data kept.
     */
    private fun <T> freshIfUnreadable(context: Context, name: String, open: (SharedPreferences) -> T): T = try {
        open(context.getSharedPreferences(name, Context.MODE_PRIVATE))
    } catch (error: Exception) {
        if (generateSequence<Throwable>(error) { it.cause }.none { it is AEADBadTagException }) throw error
        Log.w(TAG, "$name was sealed under a key this phone does not have, so it starts empty", error)
        // Not deleteSharedPreferences: a write still queued would put the unreadable file back.
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        open(prefs)
    }
}
