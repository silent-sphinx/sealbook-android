package com.sealbook.app.data.drive

import com.sealbook.app.data.model.DRIVE_FOLDER_KIND
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import java.time.Instant
import java.time.ZonedDateTime

/** The orders the drive lists in, as on desktop: items that tie are in name order. */
object DriveOrder {

    /** Case does not count, and "photo 2" comes before "photo 10". Takes names already in lower case. */
    private val NATURAL = Comparator<String> { a, b ->
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (isDigit(a[i]) && isDigit(b[j])) {
                val endA = endOfNumber(a, i)
                val endB = endOfNumber(b, j)
                val one = a.substring(i, endA).trimStart('0')
                val other = b.substring(j, endB).trimStart('0')
                // With no leading zeros, the longer number is the larger one.
                val order = compareValuesBy(one, other, { it.length }, { it })
                if (order != 0) return@Comparator order
                i = endA
                j = endB
            } else {
                if (a[i] != b[j]) return@Comparator a[i].compareTo(b[j])
                i++
                j++
            }
        }
        (a.length - i).compareTo(b.length - j)
    }

    private fun isDigit(c: Char) = c in '0'..'9'

    private fun endOfNumber(name: String, from: Int): Int {
        var end = from
        while (end < name.length && isDigit(name[end])) end++
        return end
    }

    internal fun <T> byName(items: List<T>, descending: Boolean = false, name: (T) -> String): List<T> {
        val order = if (descending) NATURAL.reversed() else NATURAL
        return items.map { name(it).lowercase() to it }.sortedWith(compareBy(order) { it.first }).map { it.second }
    }

    fun files(files: List<DriveFile>, sort: DriveSort): List<DriveFile> {
        val named = byName(files) { it.name }
        return when (sort) {
            DriveSort.NAME -> named
            DriveSort.NAME_DESC -> named.asReversed()
            DriveSort.NEWEST -> named.sortedByDescending { it.changedAt ?: Instant.EPOCH }
            DriveSort.OLDEST -> named.sortedBy { it.changedAt ?: Instant.EPOCH }
            DriveSort.LARGEST -> named.sortedByDescending { it.size }
            DriveSort.SMALLEST -> named.sortedBy { it.size }
            DriveSort.KIND -> named.sortedBy { it.kind }
            DriveSort.KIND_DESC -> named.sortedByDescending { it.kind }
        }
    }

    /** Folders are all one kind and have no size of their own, so those orders leave them by name. */
    fun folders(folders: List<DriveFolder>, sort: DriveSort): List<DriveFolder> {
        val named = byName(folders) { it.name }
        return when (sort) {
            DriveSort.NAME_DESC -> named.asReversed()
            DriveSort.NEWEST -> named.sortedByDescending { it.changedAt ?: Instant.EPOCH }
            DriveSort.OLDEST -> named.sortedBy { it.changedAt ?: Instant.EPOCH }
            else -> named
        }
    }
}

/** What the screen asks the drive for. */
data class DriveQuery(
    /** The folder in view, or null for the top. */
    val folderId: String? = null,
    val text: String = "",
    /** Keeps a search to the folder in view and those inside it. */
    val onlyHere: Boolean = false,
    val filters: DriveFilters = DriveFilters(),
    val sort: DriveSort = DriveSort.NAME,
) {
    /** Filters are enough to search by with no text. */
    val searching: Boolean get() = text.isNotBlank() || filters.picked.isNotEmpty()
}

data class DriveListing(val folders: List<DriveFolder> = emptyList(), val files: List<DriveFile> = emptyList()) {
    val ids: Set<String> get() = (folders.map { it.id } + files.map { it.id }).toSet()
}

/** What is in the folder, or everything that matches while searching. */
fun DriveTree.list(query: DriveQuery, now: ZonedDateTime = ZonedDateTime.now()): DriveListing {
    if (!query.searching) {
        return DriveListing(
            DriveOrder.folders(foldersIn(query.folderId), query.sort),
            DriveOrder.files(filesIn(query.folderId), query.sort),
        )
    }
    val inside = query.folderId?.takeIf { query.onlyHere }?.let(::subtree)
    val text = query.text.trim()
    val keeps = query.filters.test(now)
    val matchedFolders = shownFolders.filter {
        (inside == null || it.id != query.folderId && it.id in inside) &&
            it.name.contains(text, ignoreCase = true) && keeps(DRIVE_FOLDER_KIND, it.changedAt, null)
    }
    val matchedFiles = files.filter {
        (inside == null || folderOf(it) in inside) &&
            it.name.contains(text, ignoreCase = true) && keeps(it.kind, it.changedAt, it.size)
    }
    return DriveListing(DriveOrder.folders(matchedFolders, query.sort), DriveOrder.files(matchedFiles, query.sort))
}
