package com.sealbook.app.data.storage

import android.content.Context
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKeys
import com.sealbook.app.data.model.VaultObject
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The last successful vault read, kept so the app opens offline.
 *
 * Plaintext payloads rather than the sealed envelopes: opening those again needs
 * the collection key, which this device only holds once the server has released
 * a session. Storing what was already decrypted is what makes the snapshot
 * readable with no network at all.
 *
 * Encrypted at rest under a key held in the Android keystore, which is where the
 * device's own secrets already live: a snapshot in the clear would be strictly
 * weaker than what sits beside it.
 *
 * Every call swallows its failures. A snapshot is a convenience, so the right
 * behaviour when storage is full or unreadable is no offline copy, not a failed
 * read or a failed unlock.
 */
class VaultSnapshotStore(context: Context) {

    private val masterKey = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
    private val file = File(context.filesDir, "vault-snapshot.json.enc")
    private val appContext = context.applicationContext

    private fun encrypted(): EncryptedFile = EncryptedFile.Builder(
        file,
        appContext,
        masterKey,
        EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
    ).build()

    fun save(objects: List<VaultObject>) {
        try {
            // EncryptedFile refuses to overwrite, so the old copy goes first.
            if (file.exists()) file.delete()
            encrypted().openFileOutput().use { stream ->
                stream.write(serialize(objects).toByteArray(Charsets.UTF_8))
            }
        } catch (_: Throwable) {
            // Offline use will show older data, or none. Not worth failing a read.
            runCatching { file.delete() }
        }
    }

    fun load(): List<VaultObject>? {
        if (!file.exists()) return null
        return try {
            val text = encrypted().openFileInput().use { stream ->
                stream.readBytes().toString(Charsets.UTF_8)
            }
            parse(text)
        } catch (_: Throwable) {
            null
        }
    }

    fun clear() {
        runCatching { file.delete() }
    }

    val exists: Boolean get() = file.exists()

    companion object {

        fun serialize(objects: List<VaultObject>): String {
            val array = JSONArray()
            for (entry in objects) {
                array.put(
                    JSONObject().apply {
                        put("id", entry.id)
                        put("contentType", entry.contentType)
                        put("payload", entry.payload)
                    }
                )
            }
            return JSONObject().apply {
                put("version", 1)
                put("objects", array)
            }.toString()
        }

        /**
         * Null for anything this build cannot read, so a snapshot left by a
         * later version is ignored rather than half understood.
         */
        fun parse(text: String): List<VaultObject>? {
            val root = try {
                JSONObject(text)
            } catch (_: Exception) {
                return null
            }
            if (root.optInt("version", 0) != 1) return null
            val array = root.optJSONArray("objects") ?: return null
            val out = mutableListOf<VaultObject>()
            for (index in 0 until array.length()) {
                val row = array.optJSONObject(index) ?: continue
                val id = row.optString("id").takeIf { it.isNotEmpty() } ?: continue
                out.add(
                    VaultObject(
                        id = id,
                        contentType = row.optString("contentType"),
                        payload = row.optString("payload"),
                    )
                )
            }
            return out
        }
    }
}
