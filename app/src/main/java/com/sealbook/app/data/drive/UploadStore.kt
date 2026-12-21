package com.sealbook.app.data.drive

import android.content.Context
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKeys
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import uniffi.sealbook_core.AttachmentPlan
import uniffi.sealbook_core.CoreNoteAttachment
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException

/** What an upload has at the server once every chunk is in, so only its drive file is left to write. */
data class StoredUpload(val contentHash: String, val preview: CoreNoteAttachment?)

/** What an upload needs to carry on after the app has closed. */
data class UploadRecord(
    /** Also the id its drive file will have, so that a retry cannot create the file twice. */
    val id: String,
    val accountId: String,
    val uri: String,
    /** The lasting permission [uri] is read under. Without one the upload is not saved. */
    val grant: String?,
    val folderId: String,
    val name: String,
    val mime: String,
    val modifiedAt: String?,
    /** Carries the file's key, so a record is only ever stored encrypted. */
    val plan: AttachmentPlan,
    /**
     * The digest of each chunk, noted before it is sent. A resume keeps the chunks
     * the server holds, and this is how it knows they are still the file's.
     */
    val digests: List<String> = emptyList(),
    val stored: StoredUpload? = null,
) {
    fun withDigest(index: Int, digest: String): UploadRecord = copy(digests = digests.take(index) + digest)

    /** Everything it may have at the server. */
    val attachmentIds: List<String> get() = listOfNotNull(plan.attachmentId, stored?.preview?.id)

    fun toJson(): String = JSONObject()
        .put("version", VERSION)
        .put("id", id)
        .put("account", accountId)
        .put("uri", uri)
        .putOpt("grant", grant)
        .put("folder", folderId)
        .put("name", name)
        .put("mime", mime)
        .putOpt("modified_at", modifiedAt)
        .put(
            "plan",
            JSONObject()
                .put("attachment_id", plan.attachmentId)
                .put("key", plan.key)
                .put("chunk_size", plan.chunkSize.toLong())
                .put("chunk_count", plan.chunkCount.toLong())
                .put("byte_size", plan.byteSize.toLong())
                .put("padded_size", plan.paddedSize.toLong()),
        )
        .put("digests", JSONArray(digests))
        .putOpt(
            "stored",
            stored?.let {
                JSONObject().put("content_hash", it.contentHash).putOpt("preview", it.preview?.let(::previewJson))
            },
        )
        .toString()

    companion object {
        private const val VERSION = 1

        /** Null when [text] is not a record this build can read. */
        fun parse(text: String): UploadRecord? = try {
            val json = JSONObject(text)
            val plan = json.getJSONObject("plan")
            val digests = json.getJSONArray("digests")
            UploadRecord(
                id = json.getString("id"),
                accountId = json.getString("account"),
                uri = json.getString("uri"),
                grant = json.text("grant"),
                folderId = json.getString("folder"),
                name = json.getString("name"),
                mime = json.getString("mime"),
                modifiedAt = json.text("modified_at"),
                plan = AttachmentPlan(
                    attachmentId = plan.getString("attachment_id"),
                    key = plan.getString("key"),
                    chunkSize = plan.getLong("chunk_size").toUInt(),
                    chunkCount = plan.getLong("chunk_count").toUInt(),
                    byteSize = plan.getLong("byte_size").toULong(),
                    paddedSize = plan.getLong("padded_size").toULong(),
                ),
                digests = List(digests.length()) { digests.getString(it) },
                stored = json.optJSONObject("stored")?.let { stored ->
                    StoredUpload(stored.getString("content_hash"), stored.optJSONObject("preview")?.let(::preview))
                },
            ).takeIf { json.getInt("version") == VERSION }
        } catch (_: JSONException) {
            null
        }

        private fun JSONObject.text(key: String): String? = if (has(key)) getString(key) else null

        private fun previewJson(preview: CoreNoteAttachment) = JSONObject()
            .put("id", preview.id)
            .put("filename", preview.filename)
            .put("mime", preview.mimeType)
            .put("byte_size", preview.byteSize.toLong())
            .putOpt("width", preview.width?.toLong())
            .putOpt("height", preview.height?.toLong())
            .put("key", preview.adk)
            .put("content_hash", preview.contentHash)
            .put("chunk_size", preview.chunkSize.toLong())
            .put("chunk_count", preview.chunkCount.toLong())

        private fun preview(json: JSONObject): CoreNoteAttachment {
            fun number(key: String) = if (json.has(key)) json.getLong(key).toUInt() else null
            return CoreNoteAttachment(
                id = json.getString("id"),
                filename = json.getString("filename"),
                mimeType = json.getString("mime"),
                byteSize = json.getLong("byte_size").toULong(),
                width = number("width"),
                height = number("height"),
                adk = json.getString("key"),
                contentHash = json.getString("content_hash"),
                chunkSize = json.getLong("chunk_size").toUInt(),
                chunkCount = json.getLong("chunk_count").toUInt(),
                displayWidth = null,
                thumbnail = null,
                extra = "{}",
            )
        }
    }
}

/** How a record is kept on disk. The keystore is out of a JVM test's reach. */
interface RecordSealing {
    fun write(file: File, text: String)
    fun read(file: File): String
}

/** Encrypted under a keystore key, as the vault copy is, so a password change keeps the queue. */
class KeystoreSealing(context: Context) : RecordSealing {
    private val appContext = context.applicationContext
    private val masterKey by lazy { MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC) }

    private fun encrypted(file: File) = EncryptedFile.Builder(
        file, appContext, masterKey, EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
    ).build()

    override fun write(file: File, text: String) = encrypted(file).openFileOutput().use { it.write(text.toByteArray()) }

    override fun read(file: File): String = encrypted(file).openFileInput().use { it.readBytes().decodeToString() }
}

/**
 * The uploads still to finish, one file each. [dir] must be one that backups leave
 * out, as another device could read neither the records nor the files they name.
 */
class UploadStore(private val dir: File, private val sealing: RecordSealing) {

    private val staging = File(dir, "staging")

    /** Throws [IOException] when the record could not be stored, and keeps the one before it. */
    fun save(record: UploadRecord) {
        staging.mkdirs()
        // The name is part of what is sealed, so the copy is staged under the same one.
        val next = File(staging, record.id)
        next.delete()
        try {
            sealing.write(next, record.toJson())
            if (!next.renameTo(File(dir, record.id))) throw IOException("could not save an upload")
        } catch (error: GeneralSecurityException) {
            throw IOException(error)
        } finally {
            next.delete()
        }
    }

    fun delete(id: String) { File(dir, id).delete() }

    /** The id of every saved upload, without reading any. */
    fun ids(): Set<String> = dir.listFiles { file -> file.isFile }.orEmpty().mapTo(HashSet()) { it.name }

    /** Every saved upload, by name. One that cannot be read is dropped. */
    fun load(): List<UploadRecord> = dir.listFiles { file -> file.isFile }.orEmpty().mapNotNull { file ->
        val record = try {
            UploadRecord.parse(sealing.read(file))
        } catch (_: IOException) {
            null
        } catch (_: GeneralSecurityException) {
            null
        }
        if (record == null) file.delete()
        record
    }.sortedBy { it.name.lowercase() }

    fun clear() { dir.deleteRecursively() }

    companion object {
        const val DIR = "drive-uploads"
    }
}
