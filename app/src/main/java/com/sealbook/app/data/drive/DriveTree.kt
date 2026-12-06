package com.sealbook.app.data.drive

import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import uniffi.sealbook_core.CoreTreeItem
import uniffi.sealbook_core.mayReparent
import uniffi.sealbook_core.resolvedParents
import uniffi.sealbook_core.subtreeIds

/**
 * Where folders and files sit. Two devices editing offline can make folders
 * each other's parent, and a purged folder leaves its children pointing at an
 * id that is gone; core's tree rules read both as "top level", and a file whose
 * folder is missing reads as top level too.
 */
object DriveTree {

    private fun items(folders: List<DriveFolder>) = folders.map { CoreTreeItem(it.id, it.parentId) }

    /** Each folder's effective parent, with the root and a broken link as null. */
    fun parents(folders: List<DriveFolder>): Map<String, String?> =
        resolvedParents(items(folders)).mapValues { (_, parent) -> parent?.takeIf { it != DEFAULT_DRIVE_FOLDER_ID } }

    fun foldersIn(folders: List<DriveFolder>, parentId: String?): List<DriveFolder> {
        val parents = parents(folders)
        return DriveSerialization.sortFolders(
            folders.filter { it.id != DEFAULT_DRIVE_FOLDER_ID && parents[it.id] == parentId },
        )
    }

    /** A file in a folder that no longer exists reads as top level. */
    fun filesIn(files: List<DriveFile>, folders: List<DriveFolder>, folderId: String?): List<DriveFile> {
        val known = folders.mapTo(HashSet()) { it.id }
        return files.filter {
            val home = it.folderId.takeIf { id -> id != DEFAULT_DRIVE_FOLDER_ID && id in known }
            home == folderId
        }
    }

    /** The folders from the top down to [folderId], for the breadcrumb. */
    fun path(folders: List<DriveFolder>, folderId: String?): List<DriveFolder> {
        if (folderId == null) return emptyList()
        val byId = folders.associateBy { it.id }
        val parents = parents(folders)
        val out = ArrayDeque<DriveFolder>()
        var cursor: String? = folderId
        while (cursor != null) {
            out.addFirst(byId[cursor] ?: break)
            cursor = parents[cursor]
        }
        return out.toList()
    }

    fun canMove(folders: List<DriveFolder>, id: String, parentId: String?): Boolean =
        mayReparent(items(folders), id, parentId)

    fun subtree(folders: List<DriveFolder>, id: String): List<String> = subtreeIds(items(folders), id)
}
