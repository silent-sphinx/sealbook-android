package com.sealbook.app

import com.sealbook.app.data.drive.DriveTree
import com.sealbook.app.data.drive.ExportPlan
import com.sealbook.app.data.drive.ExportResult
import com.sealbook.app.data.drive.FolderPlan
import com.sealbook.app.data.drive.LeftOut
import com.sealbook.app.data.drive.LeftOutItem
import com.sealbook.app.data.drive.isMacSidecar
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uploading and downloading whole folders, with desktop's cases. */
class DriveFoldersTest {

    private fun folder(id: String, name: String, parent: String? = null, created: String? = null) =
        DriveFolder(id, name, parent, createdAt = created)

    private fun file(id: String, folder: String) = DriveFile(id = id, name = id, folderId = folder, file = null, preview = null)

    private fun plan(tree: DriveTree, parent: String?, top: String, vararg folders: List<String>): FolderPlan {
        var made = 0
        return FolderPlan.of(tree, parent, top, folders.toList()) { "new${++made}" }
    }

    @Test
    fun anUploadedTreeFillsTheOldestFolderAlreadyThere() {
        val early = "2026-01-01T00:00:00Z"
        val tree = DriveTree(
            listOf(
                folder("newer", "Photos", created = "2026-02-01T00:00:00Z"), folder("older", "Photos", created = early),
                folder("sub", "2025", "older", early), folder("elsewhere", "Raw", "newer", early),
            ),
        )
        val plan = plan(tree, null, "Photos ", listOf("2025"), listOf("2026"), listOf("Raw"), listOf("2025", "Raw"))
        assertEquals("older", plan.ids[emptyList()])
        assertEquals("sub", plan.ids[listOf("2025")])
        assertEquals(
            listOf("2026" to "older", "Raw" to "older", "Raw" to "sub"),
            plan.missing.map { it.name to it.parent },
        )
    }

    @Test
    fun aNewTreeIsMadeUnderTheOpenFolderParentsFirstAndTwoOfOneNameAreOne() {
        val tree = DriveTree(listOf(folder("open", "Open")))
        val plan = plan(tree, "open", "Trip", listOf("a"), listOf("a"), listOf("a", "b"))
        assertEquals(
            listOf(FolderPlan.Missing("new1", "Trip", "open"), FolderPlan.Missing("new2", "a", "new1"), FolderPlan.Missing("new3", "b", "new2")),
            plan.missing,
        )
    }

    @Test
    fun aDownloadKeepsTheTreeBelowEachPickedFolderAndTakesEachFileOnce() {
        val tree = DriveTree(
            listOf(folder("top", "Top"), folder("holiday", "Holiday", "top"), folder("day2", "Day 2", "holiday"), folder("other", "Other")),
            listOf(file("plan", "holiday"), file("map", "day2"), file("loose", "top"), file("stray", "other")),
        )
        val plan = ExportPlan.of(tree, listOf("holiday", "map", "loose", "gone"))
        assertEquals(listOf(listOf("Holiday"), listOf("Holiday", "Day 2")), plan.folders)
        assertEquals(
            listOf(listOf("Holiday") to "plan", listOf("Holiday", "Day 2") to "map", emptyList<String>() to "loose"),
            plan.files,
        )
    }

    @Test
    fun aDownloadMakesEmptyFolders() {
        val tree = DriveTree(listOf(folder("p", "Project"), folder("d", "Drafts", "p"), folder("o", "Old", "d")))
        val plan = ExportPlan.of(tree, listOf("p"))
        assertTrue(plan.files.isEmpty())
        assertEquals(listOf(listOf("Project"), listOf("Project", "Drafts"), listOf("Project", "Drafts", "Old")), plan.folders)
    }

    @Test
    fun aDownloadSaysWhatWasSavedWhatFailedAndIfItWasStopped() {
        assertEquals("Saved 1 file.", ExportResult(1, saved = 1).text())
        assertEquals("Saved 3 files.", ExportResult(3, saved = 3, foldersMade = 2).text())
        assertEquals("Saved 2 of 3; 1 failed.", ExportResult(3, saved = 2, failed = 1).text())
        assertEquals("Download stopped. Saved 3 of 10.", ExportResult(10, saved = 3, stopped = true).text())
        assertEquals("Download stopped. Saved 3 of 10; 1 failed.", ExportResult(10, saved = 3, failed = 1, stopped = true).text())
        assertEquals("Saved 2 folders.", ExportResult(0, foldersMade = 2).text())
        val unmade = ExportResult(3, saved = 3, foldersFailed = 1)
        assertEquals("Saved 3 files. 1 folder could not be made.", unmade.text())
        assertTrue(unmade.incomplete)
        assertFalse(ExportResult(3, saved = 3).incomplete)
        assertFalse(ExportResult(10, saved = 3, stopped = true).incomplete)
        assertFalse(unmade.nothingSaved)
        assertTrue(ExportResult(3, failed = 3).nothingSaved)
        assertFalse(ExportResult(3, saved = 2, failed = 1).nothingSaved)
    }

    @Test
    fun theNoticeNamesTheFolderAndWhatItLacksAndAddsUpSeveralUploads() {
        fun item(vararg path: String) = LeftOutItem(path.toList(), "no access")
        val none = LeftOut().plus("Whole", emptyList())
        assertNull(none.text())
        val one = none.plus("Photos", listOf(item("2025", "a.jpg")))
        assertEquals("“Photos” was not fully uploaded. Left out: “2025/a.jpg” (no access).", one.text())
        val two = one.plus("Work", listOf(item("x"), item("y")))
        assertEquals("2 folders were not fully uploaded. Left out: 3 items, such as “2025/a.jpg” (no access).", two.text())
    }

    @Test
    fun onlyFindersOwnFilesAreLeftOutUnmentioned() {
        assertTrue(isMacSidecar(".DS_Store") && isMacSidecar("._a.jpg"))
        assertFalse(isMacSidecar(".hidden") || isMacSidecar("a._b"))
    }
}
