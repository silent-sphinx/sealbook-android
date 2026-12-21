package com.sealbook.app.data.drive

import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_NAME
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import uniffi.sealbook_core.CoreTreeItem
import uniffi.sealbook_core.mayReparent
import uniffi.sealbook_core.resolvedParents
import uniffi.sealbook_core.subtreeIds

/**
 * Where folders and files sit, worked out once for each change to the drive.
 *
 * Two devices editing offline can make folders each other's parent, and a purged
 * folder leaves its children pointing at an id that is gone; core's tree rules
 * read both as "top level", and a file whose folder is missing reads as top
 * level too. The top of the drive is null here.
 */
class DriveTree(val folders: List<DriveFolder>, val files: List<DriveFile> = emptyList()) {

    private val items = folders.map { CoreTreeItem(it.id, it.parentId) }
    private val byId = folders.filter { it.id != DEFAULT_DRIVE_FOLDER_ID }.associateBy { it.id }
    private val parents: Map<String, String?> = resolvedParents(items).mapValues { (_, parent) -> parent?.takeIf { it in byId } }
    private val foldersByParent = DriveOrder.folders(byId.values.toList(), DriveSort.NAME).groupBy { parents[it.id] }
    private val filesByFolder = files.groupBy(::folderOf)

    /** Every folder but the root's own object. */
    val shownFolders: Collection<DriveFolder> get() = byId.values

    operator fun contains(id: String): Boolean = id in byId

    fun parentOf(id: String?): String? = id?.let { parents[it] }

    /** The folder a file shows in. */
    fun folderOf(file: DriveFile): String? = file.folderId.takeIf { it in byId }

    fun foldersIn(parentId: String?): List<DriveFolder> = foldersByParent[parentId].orEmpty()

    fun filesIn(folderId: String?): List<DriveFile> = filesByFolder[folderId].orEmpty()

    /** How many files and folders are directly in a folder. */
    fun countIn(id: String?): Int = foldersIn(id).size + filesIn(id).size

    /** The folders from the top down to [folderId], for the breadcrumb. */
    fun path(folderId: String?): List<DriveFolder> =
        generateSequence(folderId?.let { byId[it] }) { folder -> parents[folder.id]?.let { byId[it] } }.toList().asReversed()

    /** [folderId]'s path as a line of text. */
    fun placeText(folderId: String?): String =
        (listOf(DEFAULT_DRIVE_FOLDER_NAME) + path(folderId).map { DriveFileNames.forDisplay(it.name) }).joinToString(" / ")

    /** Only a top-level folder carries a colour, and everything inside it shows that one. */
    fun toneOf(folderId: String): String? = path(folderId).firstOrNull()?.color?.trim()?.ifEmpty { null }

    fun canMove(id: String, parentId: String?): Boolean = mayReparent(items, id, parentId)

    /** The folder and every folder inside it. */
    fun subtree(id: String): Set<String> = subtreeIds(items, id).toSet()
}
