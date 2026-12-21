package com.sealbook.app.data.model

import java.time.Instant
import java.time.OffsetDateTime

const val DRIVE_FOLDER_CONTENT_TYPE = "application/sealbook.drive-folder+json"
const val DRIVE_FILE_CONTENT_TYPE = "application/sealbook.drive-file+json"

/** Reserved by `sealbook-protocol`: the top of the drive, which is never shown, renamed or trashed. */
const val DEFAULT_DRIVE_FOLDER_ID = "00000000-0000-0000-0000-000000000007"
const val DEFAULT_DRIVE_FOLDER_NAME = "Drive"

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
)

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
    val changedAt: Instant? by lazy {
        (modifiedAt ?: updatedAt ?: createdAt)
            ?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
    }
}

enum class DriveSort(val key: String, val label: String) {
    NAME("name", "Name"),
    MODIFIED("modified", "Recently changed"),
    SIZE("size", "Size");

    companion object {
        fun fromKey(key: String?): DriveSort = entries.firstOrNull { it.key == key } ?: NAME
    }
}
