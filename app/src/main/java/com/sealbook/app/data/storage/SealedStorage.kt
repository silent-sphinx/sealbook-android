package com.sealbook.app.data.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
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

    /** The library's own default, named here because it has to be dropped when it cannot be read. */
    private const val FILE_KEYSET_PREFS = "__androidx_security_crypto_encrypted_file_pref__"

    @Synchronized
    fun preferences(context: Context, name: String): SharedPreferences = freshIfUnreadable(context, name) {
        EncryptedSharedPreferences.create(
            name,
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    /** Every file shares one keyset, so once that is dropped the files written under it stay unreadable. */
    @Synchronized
    fun file(context: Context, file: File): EncryptedFile = freshIfUnreadable(context, FILE_KEYSET_PREFS) {
        EncryptedFile.Builder(
            file,
            context,
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
        ).setKeysetPrefName(FILE_KEYSET_PREFS).build()
    }

    /**
     * Only a failed authentication tag proves the key is the wrong one. Any other
     * failure can be the Keystore's and pass, so it is raised with the data kept.
     */
    private fun <T> freshIfUnreadable(context: Context, prefs: String, open: () -> T): T = try {
        open()
    } catch (error: Exception) {
        if (generateSequence<Throwable>(error) { it.cause }.none { it is AEADBadTagException }) throw error
        Log.w(TAG, "$prefs was sealed under a key this phone does not have, so it starts empty", error)
        // Not deleteSharedPreferences: a write still queued would put the unreadable file back.
        context.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        open()
    }
}
