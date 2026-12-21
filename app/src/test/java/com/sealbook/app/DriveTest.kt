package com.sealbook.app

import com.sealbook.app.data.api.AttachmentSweep
import com.sealbook.app.data.drive.DriveDuplicates
import com.sealbook.app.data.drive.DriveFileNames
import com.sealbook.app.data.drive.DriveNames
import com.sealbook.app.data.drive.DriveSerialization
import com.sealbook.app.data.drive.DriveThumbnail
import com.sealbook.app.data.drive.DriveTransfers
import com.sealbook.app.data.drive.DriveTree
import com.sealbook.app.data.drive.UploadQueue
import com.sealbook.app.data.drive.UploadSlot
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DRIVE_FILE_CONTENT_TYPE
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreDriveName
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.LocalObject

class DriveTest {

    private val blob = "00000000-0000-4000-8000-0000000000a1"
    private val thumb = "00000000-0000-4000-8000-0000000000a2"

    private fun attachment(id: String, name: String, size: ULong = 1234u) = CoreNoteAttachment(
        id = id, filename = name, mimeType = "image/png", byteSize = size, width = 10u, height = 20u,
        adk = "a".repeat(43), contentHash = "h".repeat(43), chunkSize = 4194304u, chunkCount = 1u,
        displayWidth = null, thumbnail = null, extra = "{}",
    )

    private fun folder(id: String, parent: String? = null, name: String = id) = DriveFolder(id, name, parent)

    @Test
    fun aFileSurvivesAWriteAndARead() {
        val raw = DriveSerialization.serializeFile(
            "sunset.png", "folder-1", file = attachment(blob, "sunset.png"), preview = attachment(thumb, "preview.jpg"),
        )
        val file = DriveSerialization.parseFile("file-1", raw)
        assertEquals("sunset.png", file.name)
        assertEquals("folder-1", file.folderId)
        assertEquals(blob, file.file?.id)
        assertEquals(thumb, file.preview?.id)
        assertEquals(1234L, file.size)
    }

    @Test
    fun aRenameKeepsTheStoredBlobAndPreview() {
        val first = DriveSerialization.parseFile(
            "f", DriveSerialization.serializeFile("a.png", "x", file = attachment(blob, "a.png"), preview = attachment(thumb, "p.jpg")),
        )
        val renamed = DriveSerialization.parseFile("f", DriveSerialization.serializeFile("b.png", "y", previous = first))
        assertEquals("b.png", renamed.name)
        assertEquals("y", renamed.folderId)
        assertEquals(blob, renamed.file?.id)
        assertEquals(thumb, renamed.preview?.id)
    }

    @Test
    fun theRootIsWrittenAsNoParent() {
        val raw = DriveSerialization.serializeFolder("Docs", DEFAULT_DRIVE_FOLDER_ID)
        assertEquals(null, DriveSerialization.parseFolder("d", raw).parentId)
    }

    @Test
    fun theSweepKeepsTheFileAndItsPreview() {
        val raw = DriveSerialization.serializeFile(
            "a.png", DEFAULT_DRIVE_FOLDER_ID, file = attachment(blob, "a.png"), preview = attachment(thumb, "p.jpg"),
        )
        val ids = AttachmentSweep.referencedIds(
            listOf(LocalObject(id = "f", contentType = DRIVE_FILE_CONTENT_TYPE, revision = 1uL, tombstone = false, payload = raw)),
        )
        assertEquals(setOf(blob, thumb), ids)
    }

    @Test
    fun foldersNestUnderTheirParentsAndTheRootIsNotListed() {
        val folders = listOf(
            folder(DEFAULT_DRIVE_FOLDER_ID),
            folder("a", DEFAULT_DRIVE_FOLDER_ID),
            folder("b", "a"),
        )
        assertEquals(listOf("a"), DriveTree.foldersIn(folders, null).map { it.id })
        assertEquals(listOf("b"), DriveTree.foldersIn(folders, "a").map { it.id })
        assertEquals(listOf("a", "b"), DriveTree.path(folders, "b").map { it.id })
    }

    @Test
    fun foldersThatAreEachOthersParentsStillShow() {
        val folders = listOf(folder("a", "b"), folder("b", "a"))
        // A cycle from two offline moves must not hide both folders.
        assertTrue(DriveTree.foldersIn(folders, null).isNotEmpty())
    }

    @Test
    fun aFileInAMissingFolderReadsAsTopLevel() {
        val file = DriveSerialization.parseFile(
            "f", DriveSerialization.serializeFile("a.txt", "gone", file = attachment(blob, "a.txt")),
        )
        assertEquals(listOf(file.id), DriveTree.filesIn(listOf(file), emptyList(), null).map { it.id })
    }

    @Test
    fun aFolderCannotMoveIntoItsOwnSubtree() {
        val folders = listOf(folder("a"), folder("b", "a"), folder("c", "b"))
        assertFalse(DriveTree.canMove(folders, "a", "c"))
        assertFalse(DriveTree.canMove(folders, "a", "a"))
        assertTrue(DriveTree.canMove(folders, "c", null))
        assertTrue(DriveTree.canMove(folders, "c", "a"))
    }

    @Test
    fun namesAreMadeSafeForDiskByCoresRule() {
        assertEquals("_.._etc_passwd", DriveFileNames.forDisk("../../etc/passwd"))
        assertFalse(DriveFileNames.forDisk("a\u0000b").contains('\u0000'))
        assertEquals("_CON.txt", DriveFileNames.forDisk("CON.txt"))
        assertEquals("file", DriveFileNames.forDisk("..."))
        assertTrue(DriveFileNames.forDisk("x".repeat(500) + ".pdf").length <= 120)
        assertTrue(DriveFileNames.forDisk("x".repeat(500) + ".pdf").endsWith(".pdf"))
    }

    @Test
    fun aRightToLeftOverrideIsNotAppliedOrKept() {
        val sneaky = "photo‮gpj.exe"
        assertFalse(DriveFileNames.forDisk(sneaky).contains('‮'))
        assertFalse(DriveFileNames.forDisplay(sneaky).contains('‮'))
        assertTrue(DriveFileNames.isRisky(sneaky))
    }

    @Test
    fun programsAreFlaggedAndPicturesAreNot() {
        assertTrue(DriveFileNames.isRisky("setup.APK"))
        assertTrue(DriveFileNames.isRisky("run.sh"))
        assertFalse(DriveFileNames.isRisky("holiday.jpg"))
    }

    /** The copy on disk loses trailing spaces and dots, so the warning goes by that name. */
    @Test
    fun aProgramWithATrailingSpaceOrDotStillWarns() {
        for (name in listOf("evil.apk ", "evil.apk.", "evil.apk . ")) {
            assertTrue(name, DriveFileNames.isRisky(name))
        }
    }

    private fun slot(id: String, chunks: Int = 1, name: String = id, folder: String = "f") =
        UploadSlot(id, folder, name, chunks)

    @Test
    fun threeUploadsRunTogetherAndOnlyOneLargeOne() {
        val waiting = listOf(slot("big2", chunks = 5), slot("small"))
        assertEquals("small", UploadQueue.next(waiting, listOf(slot("big1", chunks = 5)))?.id)
        assertEquals("big2", UploadQueue.next(waiting, listOf(slot("a"), slot("b")))?.id)
        assertNull(UploadQueue.next(waiting, listOf(slot("a"), slot("b"), slot("c"))))
    }

    @Test
    fun twoUploadsOfOneNameAndFolderDoNotRunTogether() {
        val running = listOf(slot("1", name = "a.txt"))
        assertNull(UploadQueue.next(listOf(slot("2", name = "a.txt ")), running))
        assertEquals("3", UploadQueue.next(listOf(slot("3", name = "a.txt", folder = "other")), running)?.id)
    }

    private fun stored(id: String, name: String, folder: String = DEFAULT_DRIVE_FOLDER_ID, size: ULong = 1234u, hash: String = "h") =
        DriveSerialization.parseFile(
            id,
            DriveSerialization.serializeFile(name, folder, file = attachment(blob, name, size).copy(contentHash = hash)),
        )

    @Test
    fun aFileIsOnlyReadForADuplicateWhenItsNameAndSizeAreStored() {
        val files = listOf(stored("1", "a.txt", hash = "one"), stored("2", "a (2).txt", hash = "two"), stored("3", "b.txt", size = 9u))
        val none = emptySet<String>()
        assertEquals(setOf("one", "two"), DriveDuplicates.candidates(files, none, DEFAULT_DRIVE_FOLDER_ID, "a.txt", 1234, 4194304u))
        // Only a numbered copy is there: the name itself is free, so nothing is skipped.
        assertEquals(none, DriveDuplicates.candidates(files.drop(1), none, DEFAULT_DRIVE_FOLDER_ID, "a.txt", 1234, 4194304u))
        assertEquals(none, DriveDuplicates.candidates(files, none, DEFAULT_DRIVE_FOLDER_ID, "b.txt", 1234, 4194304u))
        assertEquals(none, DriveDuplicates.candidates(files, setOf("f"), "f", "a.txt", 1234, 4194304u))
        // A folder that is gone reads as the top.
        assertEquals(setOf("one", "two"), DriveDuplicates.candidates(files, none, "gone", "a.txt", 1234, 4194304u))
    }

    @Test
    fun aNewFileWhoseNameIsTakenIsNumberedAndTheTrashTakesNoName() {
        val drive = listOf(
            CoreDriveName("1", "a.txt", DEFAULT_DRIVE_FOLDER_ID, isFolder = false, hidden = false),
            CoreDriveName("2", "b.txt", DEFAULT_DRIVE_FOLDER_ID, isFolder = false, hidden = true),
        )
        assertEquals("a (2).txt", DriveNames.forNewFile(drive, "new", "a.txt ", DEFAULT_DRIVE_FOLDER_ID))
        assertEquals("b.txt", DriveNames.forNewFile(drive, "new", "b.txt", DEFAULT_DRIVE_FOLDER_ID))
    }

    @Test
    fun aProvidersModifiedTimeIsAStampAndZeroIsUnknown() {
        assertEquals("2026-12-20T10:00:00Z", DriveTransfers.modifiedStamp(1_797_760_800_123))
        assertNull(DriveTransfers.modifiedStamp(0))
        assertNull(DriveTransfers.modifiedStamp(null))
    }

    @Test
    fun aRenameKeepsWhenTheContentChanged() {
        val raw = DriveSerialization.serializeFile(
            "a.txt", DEFAULT_DRIVE_FOLDER_ID, file = attachment(blob, "a.txt"), modifiedAt = "2026-01-02T03:04:05Z",
        )
        val file = DriveSerialization.parseFile("x", raw)
        assertEquals("2026-01-02T03:04:05Z", file.modifiedAt)
        val renamed = DriveSerialization.parseFile("x", DriveSerialization.serializeFile("b.txt", file.folderId, previous = file))
        assertEquals("b.txt", renamed.name)
        assertEquals("2026-01-02T03:04:05Z", renamed.modifiedAt)
    }

    @Test
    fun sortsByNameRecencyAndSize() {
        fun file(name: String, size: ULong, updated: String) = DriveSerialization.parseFile(
            name, DriveSerialization.serializeFile(name, "x", file = attachment(blob, name, size), now = updated),
        )
        val files = listOf(
            file("b.txt", 10u, "2026-01-01T00:00:00Z"),
            file("a.txt", 30u, "2026-03-01T00:00:00Z"),
            file("C.txt", 20u, "2026-02-01T00:00:00Z"),
        )
        assertEquals(listOf("a.txt", "b.txt", "C.txt"), DriveSerialization.sortFiles(files, DriveSort.NAME).map { it.name })
        assertEquals(listOf("a.txt", "C.txt", "b.txt"), DriveSerialization.sortFiles(files, DriveSort.MODIFIED).map { it.name })
        assertEquals(listOf("a.txt", "C.txt", "b.txt"), DriveSerialization.sortFiles(files, DriveSort.SIZE).map { it.name })
    }

    @Test
    fun aLargeImageIsSampledDownBeforeItIsDecoded() {
        assertEquals(1, DriveThumbnail.sampleFor(300, 200))
        assertTrue(DriveThumbnail.sampleFor(8000, 6000) >= 16)
        assertNotNull(DriveSort.fromKey("size"))
    }
}
