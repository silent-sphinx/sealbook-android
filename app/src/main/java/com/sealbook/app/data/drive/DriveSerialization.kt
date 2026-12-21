package com.sealbook.app.data.drive

import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import uniffi.sealbook_core.CoreDriveFile
import uniffi.sealbook_core.CoreDriveFileDraft
import uniffi.sealbook_core.CoreDriveFolder
import uniffi.sealbook_core.CoreDriveFolderDraft
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.driveFileParse
import uniffi.sealbook_core.driveFileWrite
import uniffi.sealbook_core.driveFolderParse
import uniffi.sealbook_core.driveFolderWrite
import java.time.Instant

/** The wire form of a folder and a file. Every payload is written and read by core. */
object DriveSerialization {

    fun parseFolder(id: String, raw: String): DriveFolder = driveFolderParse(id, raw).toFolder()

    fun parseFile(id: String, raw: String): DriveFile = driveFileParse(id, raw).toFile()

    /** The root and a missing parent are both written as "no parent". */
    fun serializeFolder(
        name: String,
        parentId: String?,
        previous: DriveFolder? = null,
        color: String? = previous?.color,
        now: String = Instant.now().toString(),
    ): String = driveFolderWrite(
        CoreDriveFolderDraft(
            name = name,
            parentId = parentId?.takeIf { it != DEFAULT_DRIVE_FOLDER_ID },
            color = color,
            raw = previous?.raw,
        ),
        now,
    )

    /**
     * A new file needs [file]; a rename or a move passes [previous] and leaves
     * [file] null, which keeps the stored blob, preview and [modifiedAt].
     */
    fun serializeFile(
        name: String,
        folderId: String,
        previous: DriveFile? = null,
        file: CoreNoteAttachment? = null,
        preview: CoreNoteAttachment? = null,
        modifiedAt: String? = null,
        now: String = Instant.now().toString(),
    ): String = driveFileWrite(
        CoreDriveFileDraft(
            name = name,
            folderId = folderId,
            file = file,
            preview = preview,
            modifiedAt = modifiedAt,
            raw = previous?.raw,
        ),
        now,
    )

    private fun CoreDriveFolder.toFolder() = DriveFolder(
        id = id, name = name, parentId = parentId, color = color,
        createdAt = createdAt, updatedAt = updatedAt, readable = readable, raw = raw,
    )

    private fun CoreDriveFile.toFile() = DriveFile(
        id = id, name = name, folderId = folderId, file = file, preview = preview, modifiedAt = modifiedAt,
        createdAt = createdAt, updatedAt = updatedAt, readable = readable, raw = raw,
    )

    fun sortFolders(folders: List<DriveFolder>): List<DriveFolder> =
        folders.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    fun sortFiles(files: List<DriveFile>, sort: DriveSort): List<DriveFile> = when (sort) {
        DriveSort.NAME -> files.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        DriveSort.MODIFIED -> files.sortedByDescending { it.updatedAt ?: it.createdAt.orEmpty() }
        DriveSort.SIZE -> files.sortedByDescending { it.size }
    }
}
