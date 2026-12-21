package com.sealbook.app.data.drive

import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.payload.kindOf
import com.sealbook.app.data.repository.ParseMemo
import uniffi.sealbook_core.CoreDriveName
import uniffi.sealbook_core.CoreDriveRename
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.driveGiveBack
import uniffi.sealbook_core.driveKeepApart
import uniffi.sealbook_core.isNumberedFileName

/** An upload as the queue sees it. */
data class UploadSlot(val id: String, val folderId: String, val name: String, val chunks: Int)

/** Which uploads run together, as on desktop. */
object UploadQueue {

    /** A small file is mostly waiting for answers, so others fit beside it. */
    const val AT_ONCE = 3

    /**
     * The first of [waiting] that can run beside [running]. One of several chunks
     * fills the connection by itself, so only one of those runs at a time, and two
     * copies of a file sent together would both be stored, as neither would find
     * the other in the drive.
     */
    fun next(waiting: List<UploadSlot>, running: List<UploadSlot>): UploadSlot? {
        if (running.size >= AT_ONCE) return null
        return waiting.firstOrNull { slot ->
            running.none { other ->
                val alike = other.folderId == slot.folderId && other.name.trim() == slot.name.trim()
                alike || (other.chunks > 1 && slot.chunks > 1)
            }
        }
    }
}

/** Whether a folder already holds a file before it is uploaded again. */
object DriveDuplicates {

    /**
     * The content hashes [name] could match in [folderId]: those of stored files of
     * the same size, under its name or its numbered form. Empty when no stored file
     * has the name itself, so the file is only read when it might be a copy.
     */
    fun candidates(
        files: List<DriveFile>,
        folderIds: Set<String>,
        folderId: String,
        name: String,
        size: Long,
        chunkSize: UInt,
    ): Set<String> {
        fun container(id: String) = id.takeIf { it in folderIds } ?: DEFAULT_DRIVE_FOLDER_ID
        // Stored names are trimmed when written.
        val trimmed = name.trim()
        val folder = container(folderId)
        val alike = files.filter {
            container(it.folderId) == folder && (it.name == trimmed || isNumberedFileName(it.name, trimmed))
        }
        if (alike.none { it.name == trimmed }) return emptySet()
        return alike.mapNotNull { it.file }
            .filter { it.byteSize.toLong() == size && it.chunkSize == chunkSize }
            .mapTo(HashSet()) { it.contentHash }
    }
}

/** The drive as core's name rules see it. */
object DriveNames {

    /** The live drive items, then the trashed ones, which take no name but still count as folders. */
    fun of(live: List<VaultObject>, trashed: List<VaultObject>, memo: ParseMemo? = null): List<CoreDriveName> =
        live.mapNotNull { named(it, false, memo) } + trashed.mapNotNull { named(it, true, memo) }

    private fun named(obj: VaultObject, hidden: Boolean, memo: ParseMemo?): CoreDriveName? =
        when (kindOf(obj.contentType, obj.payload)) {
            CorePayloadKind.DRIVE_FILE -> {
                val file = memo?.of("driveFile", obj) { DriveSerialization.parseFile(it.id, it.payload) }
                    ?: DriveSerialization.parseFile(obj.id, obj.payload)
                CoreDriveName(file.id, file.name, file.folderId, isFolder = false, hidden = hidden)
            }
            CorePayloadKind.DRIVE_FOLDER -> {
                val folder = memo?.of("driveFolder", obj) { DriveSerialization.parseFolder(it.id, it.payload) }
                    ?: DriveSerialization.parseFolder(obj.id, obj.payload)
                CoreDriveName(folder.id, folder.name, folder.parentId, isFolder = true, hidden = hidden)
            }
            else -> null
        }

    /** The name a new file called [name] takes in [folderId], numbered when that is taken. */
    fun forNewFile(drive: List<CoreDriveName>, id: String, name: String, folderId: String): String {
        val arriving = CoreDriveName(id, name.trim(), folderId, isFolder = false, hidden = false)
        return driveKeepApart(drive, listOf(arriving)).firstOrNull()?.to ?: arriving.name
    }

    /** What [write] puts in the drive, or null when it is not of a drive item. */
    fun placed(write: Queued): CoreDriveName? = named(write.toObject(), hidden = write.tombstone, memo = null)

    /** Whether something else has the name [item] is to take, where it is to be. */
    fun isTaken(drive: List<CoreDriveName>, item: CoreDriveName): Boolean =
        driveKeepApart(drive, listOf(item)).isNotEmpty()

    /** [writes] with a new name for each drive item whose own is taken where it is going. */
    fun keepApart(drive: List<CoreDriveName>, writes: List<Queued>): Pair<List<Queued>, List<CoreDriveRename>> {
        val renames = driveKeepApart(drive, writes.mapNotNull(::placed))
        return renamed(writes, renames) to renames
    }

    /** [writes] with the names [keepApart] took away given back, except to what has been renamed since. */
    fun giveBack(writes: List<Queued>, takenAway: List<CoreDriveRename>): List<Queued> =
        renamed(writes, driveGiveBack(writes.mapNotNull(::placed), takenAway))

    private fun renamed(writes: List<Queued>, renames: List<CoreDriveRename>): List<Queued> {
        val names = renames.associate { it.id to it.to }
        return writes.map { write -> names[write.id]?.let { renamed(write, it) } ?: write }
    }

    private fun renamed(write: Queued, name: String): Queued {
        val obj = write.toObject()
        val payload = if (kindOf(obj.contentType, obj.payload) == CorePayloadKind.DRIVE_FOLDER) {
            val folder = DriveSerialization.parseFolder(obj.id, obj.payload)
            DriveSerialization.serializeFolder(name, folder.parentId, folder)
        } else {
            val file = DriveSerialization.parseFile(obj.id, obj.payload)
            DriveSerialization.serializeFile(name, file.folderId, file)
        }
        return write.copy(payload = payload)
    }

    private fun Queued.toObject() = VaultObject(id, contentType, payload)

    /** Follows the message that says what was done, so it starts with a space. */
    fun renamedText(renames: List<CoreDriveRename>): String = when (renames.size) {
        0 -> ""
        1 -> renames.single().let {
            " “${DriveFileNames.forDisplay(it.from)}” was taken, so it is now “${DriveFileNames.forDisplay(it.to)}”."
        }
        else -> " ${renames.size} were given new names, as theirs were taken."
    }
}
