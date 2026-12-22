package com.sealbook.app.data.storage

import android.content.SharedPreferences
import android.util.Base64
import com.google.crypto.tink.Aead
import com.google.crypto.tink.DeterministicAead
import java.nio.ByteBuffer
import java.security.GeneralSecurityException

/**
 * Preferences with every name and value sealed, in the format of
 * security-crypto's EncryptedSharedPreferences, which released builds used.
 *
 * A name is sealed the same way each time so that it can be looked up, and its
 * value is bound to it so that two values cannot be swapped.
 */
class SealedPreferences internal constructor(
    private val file: String,
    private val prefs: SharedPreferences,
    private val names: DeterministicAead,
    private val values: Aead,
) {
    fun contains(name: String): Boolean = prefs.contains(seal(name))

    fun getString(name: String, default: String?): String? {
        val value = open(name) ?: return default
        return if (value.getInt() == STRING) value.text() else default
    }

    fun getStringSet(name: String, default: Set<String>?): Set<String>? {
        val value = open(name) ?: return default
        if (value.getInt() != STRING_SET) return default
        return buildSet { while (value.hasRemaining()) add(value.text()) }.ifEmpty { default }
    }

    fun edit() = Editor()

    inner class Editor internal constructor() {
        private val editor = prefs.edit()

        fun putString(name: String, value: String) = put(name, STRING, listOf(value))

        fun putStringSet(name: String, value: Set<String>) = put(name, STRING_SET, value)

        fun remove(name: String) = apply { editor.remove(seal(name)) }

        /** Removes everything already stored. The key sets stay, so the store can be used again. */
        fun clear() = apply {
            prefs.all.keys.filterNot { it == NAME_KEYS || it == VALUE_KEYS }.forEach(editor::remove)
        }

        fun apply() = editor.apply()

        private fun put(name: String, type: Int, texts: Collection<String>) = apply {
            val bytes = texts.map { it.toByteArray() }
            val value = ByteBuffer.allocate(Int.SIZE_BYTES + bytes.sumOf { Int.SIZE_BYTES + it.size }).putInt(type)
            bytes.forEach { value.putInt(it.size).put(it) }
            val sealedName = seal(name)
            val sealed = guarded { values.encrypt(value.array(), sealedName.toByteArray()) }
            editor.putString(sealedName, Base64.encodeToString(sealed, Base64.NO_WRAP))
        }
    }

    private fun seal(name: String): String =
        Base64.encodeToString(guarded { names.encryptDeterministically(name.toByteArray(), file.toByteArray()) }, Base64.NO_WRAP)

    private fun open(name: String): ByteBuffer? {
        val sealedName = seal(name)
        val sealed = prefs.getString(sealedName, null) ?: return null
        return ByteBuffer.wrap(guarded { values.decrypt(Base64.decode(sealed, Base64.NO_WRAP), sealedName.toByteArray()) })
    }

    private fun ByteBuffer.text(): String = ByteArray(getInt()).also { get(it) }.decodeToString()

    private inline fun <T> guarded(work: () -> T): T = try {
        work()
    } catch (error: GeneralSecurityException) {
        throw SecurityException("$file could not be sealed or opened", error)
    }

    internal companion object {
        const val NAME_KEYS = "__androidx_security_crypto_encrypted_prefs_key_keyset__"
        const val VALUE_KEYS = "__androidx_security_crypto_encrypted_prefs_value_keyset__"

        private const val STRING = 0
        private const val STRING_SET = 1
    }
}
