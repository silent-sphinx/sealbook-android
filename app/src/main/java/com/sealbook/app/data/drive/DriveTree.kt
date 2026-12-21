package com.sealbook.app.data.drive

import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_NAME
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.payload.kindOf
import com.sealbook.app.data.repository.ParseMemo
import uniffi.sealbook_core.CorePayloadKind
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
    private val filesById = files.associateBy { it.id }
    private val filesByFolder = files.groupBy(::folderOf)

    /** Every folder but the root's own object. */
    val shownFolders: Collection<DriveFolder> get() = byId.values

    operator fun contains(id: String): Boolean = id in byId

    fun folder(id: String): DriveFolder? = byId[id]

    fun file(id: String): DriveFile? = filesById[id]

    /** The folder a file or folder shows in. */
    fun placeOf(id: String): String? = file(id)?.let(::folderOf) ?: parentOf(id)

    fun parentOf(id: String?): String? = id?.let { parents[it] }

    /** The folder a file shows in. */
    fun folderOf(file: DriveFile): String? = file.folderId.takeIf { it in byId }

    fun foldersIn(parentId: String?): List<DriveFolder> = foldersByParent[parentId].orEmpty()

    fun filesIn(folderId: String?): List<DriveFile> = filesByFolder[folderId].orEmpty()

    /** What is directly in a folder. */
    fun idsIn(id: String?): Set<String> = (foldersIn(id).map { it.id } + filesIn(id).map { it.id }).toSet()

    /**
     * [ids] without anything that sits inside a folder also in [ids], so acting on
     * the folder does not act on its contents a second time, nor what is not here.
     */
    fun outermost(ids: Collection<String>): List<String> {
        val picked = ids.toSet()
        return picked.filter { id ->
            (id in byId || id in filesById) && generateSequence(placeOf(id), ::parentOf).none { it in picked }
        }
    }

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

    companion object {
        fun of(objects: List<VaultObject>, memo: ParseMemo): DriveTree {
            val folders = mutableListOf<DriveFolder>()
            val files = mutableListOf<DriveFile>()
            for (obj in objects) {
                when (kindOf(obj.contentType, obj.payload)) {
                    CorePayloadKind.DRIVE_FOLDER ->
                        folders += memo.of("driveFolder", obj) { DriveSerialization.parseFolder(it.id, it.payload) }
                    CorePayloadKind.DRIVE_FILE ->
                        files += memo.of("driveFile", obj) { DriveSerialization.parseFile(it.id, it.payload) }
                    else -> Unit
                }
            }
            return DriveTree(folders, files)
        }
    }
}
