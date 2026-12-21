package com.sealbook.app.data.drive

import com.sealbook.app.data.TrashRules
import com.sealbook.app.data.model.DRIVE_FOLDER_CONTENT_TYPE
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.repository.VaultRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uniffi.sealbook_android.newUuid
import uniffi.sealbook_core.CoreDriveName
import uniffi.sealbook_core.CoreDriveRename

/** Choosing a name and writing it are one step, so two writes that end together cannot take one name. */
internal val driveNaming = Mutex()

/** Everything the drive holds, for a caller that has [driveNaming]. */
internal fun VaultRepository.driveNames(): List<CoreDriveName> =
    state.value.let { DriveNames.of(it.objects, it.trash.objects, parsed) }

private fun VaultRepository.driveTree(): DriveTree = DriveTree.of(state.value.objects, parsed)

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
    refuseTakenName(write)
    putAll(listOf(write))
}

private fun VaultRepository.refuseTakenName(write: Queued) {
    val item = requireNotNull(DriveNames.placed(write)) { "Not a drive item." }
    check(!DriveNames.isTaken(driveNames(), item)) {
        "There is already a ${if (item.isFolder) "folder" else "file"} called “${DriveFileNames.forDisplay(item.name)}” here."
    }
}

/** Moves [ids] into [target], the top when null. Returns null when they are all there already. */
suspend fun VaultRepository.moveInDrive(ids: Collection<String>, target: String?): DriveMove? = driveNaming.withLock {
    val tree = driveTree()
    check(target == null || target in tree) { "That folder is no longer there." }
    val places = DriveMoves.places(tree, ids, target)
    if (places.isEmpty()) return@withLock null
    val (writes, renames) = DriveNames.keepApart(driveNames(), DriveMoves.writes(tree, places.mapValues { target }))
    putAll(writes)
    DriveMove(places, target, renames)
}

/** Makes a folder called [name] in [parent] and moves [ids] into it. */
suspend fun VaultRepository.moveToNewFolder(ids: Collection<String>, name: String, parent: String?): DriveMove =
    driveNaming.withLock {
        val tree = driveTree()
        check(parent == null || parent in tree) { "That folder is no longer there." }
        val folder = Queued(newUuid(), DRIVE_FOLDER_CONTENT_TYPE, DriveSerialization.serializeFolder(name, parent))
        refuseTakenName(folder)
        val places = DriveMoves.places(tree, ids, folder.id)
        val moves = DriveMoves.writes(tree, places.mapValues { folder.id }, judgedBy = { parent })
        val (writes, renames) = DriveNames.keepApart(driveNames(), listOf(folder) + moves)
        putAll(writes)
        DriveMove(places, folder.id, renames, madeFolder = true)
    }

/** Undoes [move], and returns what could not have its old name back. */
suspend fun VaultRepository.undoMove(move: DriveMove): List<CoreDriveRename> = driveNaming.withLock {
    val tree = driveTree()
    val (writes, renames) = DriveMoves.back(tree, driveNames(), move)
    val emptied = move.madeFolder && tree.idsIn(move.to) == writes.mapTo(HashSet()) { it.id }
    val made = if (emptied) state.value.objects.filter { it.id == move.to } else emptyList()
    putAll(writes + TrashRules.trashWrites(made))
    renames
}

/** Takes [ids] back out of the trash, passing over any that have left it since. */
suspend fun VaultRepository.undoTrash(ids: Collection<String>): List<CoreDriveRename> {
    val trash = state.value.trash
    val held = trash.objects.mapTo(HashSet()) { it.id }
    val writes = ids.filter { it in held }.map { TrashRules.restoreWrite(trash, it) }
    check(writes.isNotEmpty()) { "What was deleted is no longer in the trash." }
    return putKeepingApart(writes)
}

/** Makes what [picked] needs inside [parent], and returns the drive folder for each of its folders. */
suspend fun VaultRepository.makeFolders(picked: PickedTree, parent: String?): Map<FolderPath, String> = driveNaming.withLock {
    val tree = driveTree()
    check(parent == null || parent in tree) { "That folder is no longer there." }
    val plan = FolderPlan.of(tree, parent, picked.name, picked.folders, ::newUuid)
    putAll(plan.missing.map { Queued(it.id, DRIVE_FOLDER_CONTENT_TYPE, DriveSerialization.serializeFolder(it.name, it.parent)) })
    plan.ids
}
