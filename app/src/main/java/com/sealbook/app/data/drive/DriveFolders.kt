package com.sealbook.app.data.drive

import android.net.Uri

/** A file or folder's names from a chosen folder down to it. The chosen folder itself is empty. */
typealias FolderPath = List<String>

class PickedFile(val path: FolderPath, val uri: Uri)

/** Something a folder upload could not take, and why. */
data class LeftOutItem(val path: FolderPath, val reason: String)

/** What is in a folder picked for upload. */
class PickedTree(
    val name: String,
    /** Each folder comes before those inside it. */
    val folders: List<FolderPath>,
    val files: List<PickedFile>,
    val unreadable: List<LeftOutItem>,
)

/** Which drive folders an uploaded tree goes into. */
class FolderPlan(
    /** The drive folder for each folder of the tree. */
    val ids: Map<FolderPath, String>,
    /** Those the drive does not have yet, each before those inside it. */
    val missing: List<Missing>,
) {
    data class Missing(val id: String, val name: String, val parent: String?)

    companion object {
        /** Matches the tree to the folders in [parent] by name, taking the oldest when several share one. */
        fun of(
            tree: DriveTree,
            parent: String?,
            topName: String,
            folders: List<FolderPath>,
            newId: () -> String,
        ): FolderPlan {
            val ids = LinkedHashMap<FolderPath, String>()
            val missing = mutableListOf<Missing>()
            for (path in listOf<FolderPath>(emptyList()) + folders) {
                // A provider may hold two folders of one name, which are filled as one.
                if (path in ids) continue
                // Stored names are trimmed when written.
                val name = (path.lastOrNull() ?: topName).trim()
                val above = if (path.isEmpty()) parent else ids[path.dropLast(1)] ?: continue
                val stored = tree.foldersIn(above).filter { it.name == name }
                    .minWithOrNull(compareBy({ it.createdAt.orEmpty() }, { it.id }))
                ids[path] = stored?.id ?: newId().also { missing += Missing(it, name, above) }
            }
            return FolderPlan(ids, missing)
        }
    }
}

/** What a download of files and folders writes. */
data class ExportPlan(
    /** Every folder, empty ones too, each before those inside it. */
    val folders: List<FolderPath>,
    /** Each file with the folder it goes in. */
    val files: List<Pair<FolderPath, String>>,
) {
    companion object {
        /** Each picked folder keeps its name and what is below it, and none of what is above. */
        fun of(tree: DriveTree, ids: Collection<String>): ExportPlan {
            val folders = mutableListOf<FolderPath>()
            val files = mutableListOf<Pair<FolderPath, String>>()
            fun add(id: String, above: FolderPath) {
                val path = above + (tree.folder(id) ?: return).name
                folders += path
                tree.filesIn(id).forEach { files += path to it.id }
                tree.foldersIn(id).forEach { add(it.id, path) }
            }
            for (id in tree.outermost(ids)) {
                if (tree.file(id) != null) files += emptyList<String>() to id else add(id, emptyList())
            }
            return ExportPlan(folders, files)
        }
    }
}

/** How a download of several files went. */
data class ExportResult(
    val total: Int,
    val saved: Int = 0,
    val failed: Int = 0,
    val foldersMade: Int = 0,
    val foldersFailed: Int = 0,
    val stopped: Boolean = false,
) {
    val incomplete: Boolean get() = failed > 0 || foldersFailed > 0

    /** Everything that was tried failed, as opposed to some of it. */
    val nothingSaved: Boolean get() = incomplete && saved == 0 && (failed > 0 || foldersMade == 0)

    fun text(): String {
        val saved = when {
            stopped -> "Download stopped. Saved $saved of $total"
            total == 0 -> "Saved ${counted(foldersMade, "folder")}"
            failed > 0 -> "Saved $saved of $total"
            else -> "Saved ${counted(saved, "file")}"
        }
        val failures = if (failed > 0) "; $failed failed." else "."
        val unmade = if (foldersFailed > 0) " ${counted(foldersFailed, "folder")} could not be made." else ""
        return saved + failures + unmade
    }
}

/**
 * What folder uploads could not take, kept until it is dismissed so that an
 * incomplete upload is not mistaken for a whole one.
 */
data class LeftOut(
    private val uploads: Int = 0,
    /** The first folder that was uploaded in part. */
    private val name: String = "",
    private val items: Int = 0,
    /** One thing left out, and why. */
    private val example: String = "",
) {
    /** Adds what the upload of the folder [name] left out. */
    fun plus(name: String, items: List<LeftOutItem>): LeftOut {
        val first = items.firstOrNull() ?: return this
        val total = this.items + items.size
        if (uploads > 0) return copy(uploads = uploads + 1, items = total)
        val path = first.path.ifEmpty { listOf(name) }.joinToString("/")
        return LeftOut(1, DriveFileNames.forDisplay(name), total, "“${DriveFileNames.forDisplay(path)}” (${first.reason})")
    }

    /** Null when nothing was left out. */
    fun text(): String? {
        val what = when (uploads) {
            0 -> return null
            1 -> "“$name” was"
            else -> "$uploads folders were"
        }
        val left = if (items == 1) example else "${counted(items, "item")}, such as $example"
        return "$what not fully uploaded. Left out: $left."
    }
}

internal fun counted(count: Int, noun: String): String = "$count $noun${if (count == 1) "" else "s"}"

/** Finder's own metadata, which it writes beside files on shared and removable disks. */
internal fun isMacSidecar(name: String): Boolean = name == ".DS_Store" || name.startsWith("._")
