package com.sealbook.app.data.drive

import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DRIVE_FILE_CONTENT_TYPE
import com.sealbook.app.data.model.DRIVE_FOLDER_CONTENT_TYPE
import com.sealbook.app.data.offline.Queued
import uniffi.sealbook_core.CoreDriveName
import uniffi.sealbook_core.CoreDriveRename

/** A move that was made, with what it takes to put it right. */
data class DriveMove(
    /** The folder each item came from, null being the top. */
    val places: Map<String, String?>,
    val to: String?,
    val renames: List<CoreDriveRename>,
    /** Whether [to] was made for this move, so that undoing it takes the folder away again. */
    val madeFolder: Boolean = false,
)

/** What a move of several items writes, and what undoing it does. */
object DriveMoves {

    /** Where each item that a move of [ids] to [target] would shift is now. */
    fun places(tree: DriveTree, ids: Collection<String>, target: String?): Map<String, String?> =
        tree.outermost(ids).associateWith(tree::placeOf).filterValues { it != target }

    /**
     * The writes that put each item in the folder it is paired with. [judgedBy]
     * stands in for a folder that is only now being made, which the tree does not
     * know yet: whatever could not go in its parent cannot go in it.
     */
    fun writes(tree: DriveTree, moves: Map<String, String?>, judgedBy: (String?) -> String? = { it }): List<Queued> =
        moves.map { (id, target) ->
            val file = tree.file(id)
            if (file != null) {
                val payload = DriveSerialization.serializeFile(file.name, target ?: DEFAULT_DRIVE_FOLDER_ID, file)
                Queued(id, DRIVE_FILE_CONTENT_TYPE, payload)
            } else {
                val folder = checkNotNull(tree.folder(id)) { "This is no longer in the drive." }
                check(tree.canMove(id, judgedBy(target))) { "A folder cannot go inside itself." }
                Queued(id, DRIVE_FOLDER_CONTENT_TYPE, DriveSerialization.serializeFolder(folder.name, target, folder))
            }
        }

    /** The items [move] would return: those still where it put them. */
    fun returning(tree: DriveTree, move: DriveMove): Map<String, String?> =
        move.places.filterKeys { it in tree.idsIn(move.to) }

    /**
     * The writes that return each item to its own folder and the name it had there,
     * leaving alone what has been moved on or renamed since, with what had to be
     * renamed because its old name is taken by now.
     */
    fun back(tree: DriveTree, drive: List<CoreDriveName>, move: DriveMove): Pair<List<Queued>, List<CoreDriveRename>> {
        val returning = returning(tree, move)
        check(returning.isNotEmpty()) { "What was moved is no longer there." }
        check(returning.values.all { it == null || it in tree }) { "The folder it came from is no longer there." }
        return DriveNames.keepApart(drive, DriveNames.giveBack(writes(tree, returning), move.renames))
    }
}
