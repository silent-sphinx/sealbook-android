package com.sealbook.app.data.model

import uniffi.sealbook_core.fileKindLabel
import java.time.Instant
import java.time.OffsetDateTime

const val DRIVE_FOLDER_CONTENT_TYPE = "application/sealbook.drive-folder+json"
const val DRIVE_FILE_CONTENT_TYPE = "application/sealbook.drive-file+json"

/** Reserved by `sealbook-protocol`: the top of the drive, which is never shown, renamed or trashed. */
const val DEFAULT_DRIVE_FOLDER_ID = "00000000-0000-0000-0000-000000000007"
const val DEFAULT_DRIVE_FOLDER_NAME = "Drive"

/** What a folder's kind is called, beside those core gives files. */
const val DRIVE_FOLDER_KIND = "Folder"

internal fun momentOf(stamp: String?): Instant? =
    stamp?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

/** A folder in the drive. A top-level folder has no [parentId], or the root's. */
data class DriveFolder(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val color: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    /** False for a payload from a newer schema major, which is not written over. */
    val readable: Boolean = true,
    val raw: String = "",
) {
    val changedAt: Instant? by lazy { momentOf(updatedAt) }
}

/** One stored file: a name and a folder, pointing at an encrypted blob on the server. */
data class DriveFile(
    val id: String,
    val name: String,
    val folderId: String = DEFAULT_DRIVE_FOLDER_ID,
    val file: uniffi.sealbook_core.CoreNoteAttachment?,
    /** The small image shown in the grid, a blob of its own. */
    val preview: uniffi.sealbook_core.CoreNoteAttachment?,
    /** When the content last changed on the device it came from, which a rename leaves alone. */
    val modifiedAt: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val readable: Boolean = true,
    val raw: String = "",
) {
    val size: Long get() = file?.byteSize?.toLong() ?: 0L
    val mimeType: String get() = file?.mimeType.orEmpty()

    /**
     * When the content last changed. A file stored without that date has the day it
     * was last renamed or moved, or else added.
     */
    val changedAt: Instant? by lazy { momentOf(modifiedAt ?: updatedAt ?: createdAt) }

    /** "PDF", "Image" and so on, by the name alone. */
    val kind: String by lazy { fileKindLabel(name) }
}

enum class DriveSort(val key: String, val label: String) {
    NAME("name", "Name A to Z"),
    NAME_DESC("name-desc", "Name Z to A"),
    NEWEST("newest", "Newest first"),
    OLDEST("oldest", "Oldest first"),
    LARGEST("largest", "Largest first"),
    SMALLEST("smallest", "Smallest first"),
    KIND("kind", "Kind A to Z"),
    KIND_DESC("kind-desc", "Kind Z to A");

    companion object {
        /** Keys stored before each order could be reversed. */
        private val OLD_KEYS = mapOf("modified" to NEWEST, "size" to LARGEST)

        fun fromKey(key: String?): DriveSort = entries.firstOrNull { it.key == key } ?: OLD_KEYS[key] ?: NAME
    }
}
