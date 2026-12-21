package com.sealbook.app.data.drive

import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.repository.VaultRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uniffi.sealbook_core.CoreDriveName
import uniffi.sealbook_core.CoreDriveRename

/** Choosing a name and writing it are one step, so two writes that end together cannot take one name. */
internal val driveNaming = Mutex()

/** Everything the drive holds, for a caller that has [driveNaming]. */
internal fun VaultRepository.driveNames(): List<CoreDriveName> =
    state.value.let { DriveNames.of(it.objects, it.trash.objects, parsed) }

/**
 * Writes [writes], numbering each drive item whose name is taken where it is
 * going, and returns what was renamed. Writes of anything else go as they are.
 */
suspend fun VaultRepository.putKeepingApart(writes: List<Queued>): List<CoreDriveRename> {
    if (writes.all { DriveNames.placed(it) == null }) {
        putAll(writes)
        return emptyList()
    }
    return driveNaming.withLock {
        val (named, renames) = DriveNames.keepApart(driveNames(), writes)
        putAll(named)
        renames
    }
}

/** Writes a file or folder under a name someone typed, which is refused rather than numbered when it is taken. */
suspend fun VaultRepository.putAsNamed(write: Queued) = driveNaming.withLock {
    val item = requireNotNull(DriveNames.placed(write)) { "Not a drive item." }
    check(!DriveNames.isTaken(driveNames(), item)) {
        "There is already a ${if (item.isFolder) "folder" else "file"} called “${DriveFileNames.forDisplay(item.name)}” here."
    }
    putAll(listOf(write))
}
