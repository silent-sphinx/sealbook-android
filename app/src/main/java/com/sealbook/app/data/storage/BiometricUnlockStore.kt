package com.sealbook.app.data.storage

import android.os.Build
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The account password, sealed under a fingerprint-gated Keystore key.
 *
 * Sign-in is OPAQUE over the password, so a device that unlocks by fingerprint still
 * has to produce the password itself; there is no key the server would accept instead.
 * The password is therefore kept here rather than derived, and the Keystore key that
 * seals it is hardware-bound, needs a fresh Class 3 biometric for every single use,
 * and is destroyed by the platform as soon as a new fingerprint is enrolled.
 */
class BiometricUnlockStore(context: Context) {
    private val masterKey = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
    private val prefs = EncryptedSharedPreferences.create(
        "sealbook_biometric",
        masterKey,
        context,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    val isEnrolled: Boolean get() = prefs.contains(PREF_IV) && prefs.contains(PREF_SEALED)

    /** A cipher to hand to BiometricPrompt before [seal]. Rotates the key each time. */
    fun encryptCipher(): Cipher = Cipher.getInstance(TRANSFORMATION).apply {
        init(Cipher.ENCRYPT_MODE, freshSecretKey())
    }

    /** Stores the password under the just-authenticated [cipher] from [encryptCipher]. */
    fun seal(cipher: Cipher, password: String) {
        val sealed = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(PREF_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(PREF_SEALED, Base64.encodeToString(sealed, Base64.NO_WRAP))
            .apply()
    }

    /**
     * A cipher to hand to BiometricPrompt before [open], or null when there is nothing
     * to unlock with. A key the platform invalidated — a fingerprint was added or the
     * screen lock was removed — takes the enrollment down with it.
     */
    fun decryptCipher(): Cipher? {
        val iv = prefs.getString(PREF_IV, null) ?: return null
        val key = existingSecretKey() ?: run { clear(); return null }
        return try {
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, Base64.decode(iv, Base64.NO_WRAP)))
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            clear()
            null
        } catch (_: Exception) {
            null
        }
    }

    /** The password, from the just-authenticated [cipher] from [decryptCipher]. */
    fun open(cipher: Cipher): String? {
        val sealed = prefs.getString(PREF_SEALED, null) ?: return null
        return try {
            String(cipher.doFinal(Base64.decode(sealed, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        prefs.edit().remove(PREF_IV).remove(PREF_SEALED).apply()
        runCatching { keyStore().deleteEntry(KEY_ALIAS) }
    }

    private fun keyStore() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingSecretKey(): SecretKey? =
        runCatching { keyStore().getKey(KEY_ALIAS, null) as? SecretKey }.getOrNull()

    private fun freshSecretKey(): SecretKey {
        runCatching { keyStore().deleteEntry(KEY_ALIAS) }
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                } else {
                    @Suppress("DEPRECATION")
                    setUserAuthenticationValidityDurationSeconds(-1)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "sealbook_biometric_unlock"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val PREF_IV = "iv"
        const val PREF_SEALED = "sealed_password"
    }
}
