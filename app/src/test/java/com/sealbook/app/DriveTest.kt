package com.sealbook.app

import com.sealbook.app.data.TrashRules
import com.sealbook.app.data.api.AttachmentSweep
import com.sealbook.app.data.drive.DriveDuplicates
import com.sealbook.app.data.drive.DriveFileNames
import com.sealbook.app.data.drive.DriveNames
import com.sealbook.app.data.drive.DriveOrder
import com.sealbook.app.data.drive.DriveSerialization
import com.sealbook.app.data.drive.DriveThumbnail
import com.sealbook.app.data.drive.DriveTransfer
import com.sealbook.app.data.drive.DriveTransfers
import com.sealbook.app.data.drive.DriveTree
import com.sealbook.app.data.drive.TransferState
import com.sealbook.app.data.drive.TransferSummary
import com.sealbook.app.data.drive.UploadQueue
import com.sealbook.app.data.drive.UploadSlot
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DRIVE_FILE_CONTENT_TYPE
import com.sealbook.app.data.model.DRIVE_FOLDER_CONTENT_TYPE
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.offline.Queued
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals(listOf("a"), DriveTree(folders).foldersIn(null).map { it.id })
        assertEquals(listOf("b"), DriveTree(folders).foldersIn("a").map { it.id })
        assertEquals(listOf("a", "b"), DriveTree(folders).path("b").map { it.id })
    }

    @Test
    fun foldersThatAreEachOthersParentsStillShow() {
        val folders = listOf(folder("a", "b"), folder("b", "a"))
        // A cycle from two offline moves must not hide both folders.
        assertTrue(DriveTree(folders).foldersIn(null).isNotEmpty())
    }

    @Test
    fun aFileInAMissingFolderReadsAsTopLevel() {
        val file = DriveSerialization.parseFile(
            "f", DriveSerialization.serializeFile("a.txt", "gone", file = attachment(blob, "a.txt")),
        )
        assertEquals(listOf(file.id), DriveTree(emptyList(), listOf(file)).filesIn(null).map { it.id })
    }

    @Test
    fun aFolderCannotMoveIntoItsOwnSubtree() {
        val folders = listOf(folder("a"), folder("b", "a"), folder("c", "b"))
        assertFalse(DriveTree(folders).canMove("a", "c"))
        assertFalse(DriveTree(folders).canMove("a", "a"))
        assertTrue(DriveTree(folders).canMove("c", null))
        assertTrue(DriveTree(folders).canMove("c", "a"))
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
        assertEquals(listOf("a.txt", "b.txt", "C.txt"), DriveOrder.files(files, DriveSort.NAME).map { it.name })
        assertEquals(listOf("a.txt", "C.txt", "b.txt"), DriveOrder.files(files, DriveSort.NEWEST).map { it.name })
        assertEquals(listOf("a.txt", "C.txt", "b.txt"), DriveOrder.files(files, DriveSort.LARGEST).map { it.name })
    }

    @Test
    fun recencyGoesByWhenTheContentChangedAndComparesInstants() {
        fun file(name: String, modified: String?, updated: String) = DriveSerialization.parseFile(
            name,
            DriveSerialization.serializeFile(name, "x", file = attachment(blob, name), modifiedAt = modified, now = updated),
        )
        val files = listOf(
            // Uploaded last, but its content is the oldest.
            file("old", "2020-01-01T00:00:00Z", "2026-05-01T00:00:00Z"),
            file("undated", null, "2026-03-01T00:00:00Z"),
            // Later than "zulu", though it sorts before it as a string.
            file("offset", "2026-04-01T10:00:00-05:00", "2026-04-02T00:00:00Z"),
            file("zulu", "2026-04-01T12:00:00Z", "2026-04-02T00:00:00Z"),
        )
        assertEquals(listOf("offset", "zulu", "undated", "old"), DriveOrder.files(files, DriveSort.NEWEST).map { it.name })
        assertEquals("2026-03-01T00:00:00Z", files[1].changedAt.toString())
        assertNull(files[0].copy(modifiedAt = "not a date").changedAt)
    }

    private fun fileWrite(id: String, name: String, folder: String = DEFAULT_DRIVE_FOLDER_ID) = Queued(
        id, DRIVE_FILE_CONTENT_TYPE,
        DriveSerialization.serializeFile(name, folder, file = attachment(blob, name), modifiedAt = "2026-01-02T03:04:05Z"),
    )

    private fun folderWrite(id: String, name: String, parent: String? = null) =
        Queued(id, DRIVE_FOLDER_CONTENT_TYPE, DriveSerialization.serializeFolder(name, parent, color = "#112233"))

    private fun drive(vararg writes: Queued) = DriveNames.of(writes.map { VaultObject(it.id, it.contentType, it.payload) }, emptyList())

    @Test
    fun aMovedItemIsNumberedWhereItsNameIsTakenAndKeepsTheRest() {
        val drive = drive(folderWrite("f", "Docs"), fileWrite("1", "a.txt", "f"), fileWrite("2", "a.txt"), folderWrite("g", "Docs", "f"))
        val (writes, renames) = DriveNames.keepApart(drive, listOf(fileWrite("2", "a.txt", "f"), folderWrite("g", "Docs")))

        val file = DriveSerialization.parseFile("2", writes[0].payload)
        assertEquals("a (2).txt", file.name)
        assertEquals("f", file.folderId)
        assertEquals("2026-01-02T03:04:05Z", file.modifiedAt)
        assertEquals(blob, file.file?.id)
        val folder = DriveSerialization.parseFolder("g", writes[1].payload)
        assertEquals("Docs (2)", folder.name)
        assertEquals("#112233", folder.color)
        assertEquals(" 2 were given new names, as theirs were taken.", DriveNames.renamedText(renames))
        assertEquals(" “a.txt” was taken, so it is now “a (2).txt”.", DriveNames.renamedText(renames.take(1)))
    }

    @Test
    fun aMoveToAFolderWithoutTheNameIsWrittenAsItIs() {
        val write = fileWrite("2", "a.txt", "f")
        val (writes, renames) = DriveNames.keepApart(drive(folderWrite("f", "Docs"), fileWrite("2", "a.txt")), listOf(write))
        assertEquals(listOf(write), writes)
        assertEquals("", DriveNames.renamedText(renames))
    }

    @Test
    fun aFileRestoredWhereItsNameWasTakenIsNumbered() {
        val stamped = JSONObject(fileWrite("old", "a.txt").payload).put("trashedAt", "2026-11-01T00:00:00Z").toString()
        val new = fileWrite("new", "a.txt")
        val (live, trash) = TrashRules.split(
            listOf(VaultObject("old", DRIVE_FILE_CONTENT_TYPE, stamped), VaultObject(new.id, new.contentType, new.payload)),
        )
        val (writes, _) = DriveNames.keepApart(DriveNames.of(live, trash.objects), listOf(TrashRules.restoreWrite(trash, "old")))
        assertEquals("a (2).txt", DriveSerialization.parseFile("old", writes.single().payload).name)
        assertFalse(JSONObject(writes.single().payload).has("trashedAt"))
    }

    @Test
    fun aTypedNameIsTakenOnlyByAnotherItemOfItsKindInItsFolder() {
        val drive = drive(folderWrite("f", "Docs"), fileWrite("1", "a.txt"), fileWrite("2", "b.txt"))
        fun taken(write: Queued) = DriveNames.isTaken(drive, DriveNames.placed(write)!!)
        assertTrue(taken(fileWrite("2", "a.txt")))
        assertFalse(taken(fileWrite("1", "a.txt")))
        assertFalse(taken(fileWrite("2", "a.txt", "f")))
        assertTrue(taken(folderWrite("new", "Docs")))
        assertFalse(taken(folderWrite("new", "a.txt")))
    }

    @Test
    fun theSummaryCountsTransfersAndLeavesOpenedFilesOutOfRetryAll() {
        fun transfer(state: TransferState, upload: Boolean = true, opens: Boolean = false) =
            DriveTransfer("$state$upload$opens", "a", upload, state = state, opens = opens)
        val mixed = TransferSummary.of(
            listOf(
                transfer(TransferState.QUEUED), transfer(TransferState.FAILED),
                transfer(TransferState.RUNNING, upload = false), transfer(TransferState.SKIPPED),
            ),
        )
        assertEquals("2 uploads, 1 failed · 1 download · 1 finished", mixed.text)
        assertTrue(mixed.canRetryAll && mixed.active && mixed.dropsUploads)

        val opened = TransferSummary.of(listOf(transfer(TransferState.FAILED, upload = false, opens = true)))
        assertEquals("1 download, 1 failed", opened.text)
        assertFalse(opened.canRetryAll || opened.active || opened.dropsUploads)
        assertTrue(TransferSummary.of(listOf(transfer(TransferState.FAILED, upload = false))).canRetryAll)

        val paused = TransferSummary.of(listOf(transfer(TransferState.PAUSED), transfer(TransferState.PAUSED), transfer(TransferState.FAILED)))
        assertEquals("3 uploads, 2 paused, 1 failed", paused.text)
        assertTrue(paused.canRetryAll && paused.dropsUploads)
        assertFalse(paused.active)

        val unknownSize = transfer(TransferState.FAILED).copy(canRetry = false)
        assertFalse(TransferSummary.of(listOf(unknownSize)).canRetryAll)
    }

    @Test
    fun aLargeImageIsSampledDownBeforeItIsDecoded() {
        assertEquals(1, DriveThumbnail.sampleFor(300, 200))
        assertTrue(DriveThumbnail.sampleFor(8000, 6000) >= 16)
    }
}
