package com.sealbook.app

import com.sealbook.app.data.drive.DriveMove
import com.sealbook.app.data.drive.DriveMoves
import com.sealbook.app.data.drive.DriveNames
import com.sealbook.app.data.drive.DriveSerialization
import com.sealbook.app.data.drive.DriveTree
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DRIVE_FILE_CONTENT_TYPE
import com.sealbook.app.data.model.DRIVE_FOLDER_CONTENT_TYPE
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.repository.ParseMemo
import com.sealbook.app.ui.drive.DriveFacts
import com.sealbook.app.viewmodel.DriveUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import uniffi.sealbook_core.CoreDriveRename
import uniffi.sealbook_core.CoreNoteAttachment

/** Acting on several items, moving them and undoing it, with desktop's cases. */
class DriveMoveTest {

    private fun folder(id: String, parent: String? = null, name: String = id) =
        VaultObject(id, DRIVE_FOLDER_CONTENT_TYPE, DriveSerialization.serializeFolder(name, parent))

    private fun file(id: String, folder: String? = null, name: String = id, size: ULong = 1u): VaultObject {
        val blob = CoreNoteAttachment(
            id = "blob", filename = name, mimeType = "", byteSize = size, width = null, height = null,
            adk = "a", contentHash = "h", chunkSize = 1u, chunkCount = 1u, displayWidth = null, thumbnail = null, extra = "{}",
        )
        return VaultObject(id, DRIVE_FILE_CONTENT_TYPE, DriveSerialization.serializeFile(name, folder ?: DEFAULT_DRIVE_FOLDER_ID, file = blob))
    }

    private fun tree(objects: List<VaultObject>) = DriveTree.of(objects, ParseMemo())

    private fun List<VaultObject>.with(writes: List<Queued>): List<VaultObject> {
        val written = writes.associateBy { it.id }
        return filter { it.id !in written } + writes.map { VaultObject(it.id, it.contentType, it.payload) }
    }

    /** What the vault does for a move, on a plain list. */
    private fun List<VaultObject>.move(ids: Collection<String>, to: String?): Pair<List<VaultObject>, DriveMove> {
        val tree = tree(this)
        val places = DriveMoves.places(tree, ids, to)
        val (writes, renames) = DriveNames.keepApart(DriveNames.of(this, emptyList()), DriveMoves.writes(tree, places.mapValues { to }))
        return with(writes) to DriveMove(places, to, renames)
    }

    private fun List<VaultObject>.undo(move: DriveMove): Pair<List<VaultObject>, List<CoreDriveRename>> {
        val (writes, renames) = DriveMoves.back(tree(this), DriveNames.of(this, emptyList()), move)
        return with(writes) to renames
    }

    private val nested = listOf(folder("top"), folder("child", "top"), folder("other"), file("inside", "child"), file("loose"))

    @Test
    fun whatAPickedFolderHoldsIsLeftOut() {
        val tree = tree(nested)
        assertEquals(listOf("top", "loose"), tree.outermost(listOf("top", "child", "inside", "loose")))
        assertEquals(listOf("inside"), tree.outermost(listOf("inside", "gone")))
    }

    @Test
    fun aMoveTakesOnlyTheOutermostAndSkipsWhatIsThereAlready() {
        val (after, move) = nested.move(listOf("top", "inside", "loose"), "other")
        assertEquals(mapOf("top" to null, "loose" to null), move.places)
        assertEquals("child", tree(after).placeOf("inside"))
        assertEquals("other", tree(after).placeOf("top"))
        assertEquals(emptyMap<String, String?>(), DriveMoves.places(tree(after), listOf("top", "loose"), "other"))
    }

    @Test
    fun aFolderCannotGoInsideItselfNorInANewFolderMadeThere() {
        val tree = tree(nested)
        assertThrows(IllegalStateException::class.java) { DriveMoves.writes(tree, mapOf("top" to "child")) }
        assertThrows(IllegalStateException::class.java) { DriveMoves.writes(tree, mapOf("top" to "new"), judgedBy = { "child" }) }
        val writes = DriveMoves.writes(tree, mapOf("child" to "new", "loose" to "new"), judgedBy = { null })
        assertEquals(listOf("new", "new"), writes.map { DriveNames.placed(it)?.folderId })
    }

    @Test
    fun undoingAMoveGivesBackTheFolderAndTheName() {
        val before = listOf(folder("a"), folder("b"), folder("to"), file("1", "a", "x.txt"), file("2", "b", "x.txt"), file("3", "to", "x.txt"))
        val (after, move) = before.move(listOf("1", "2"), "to")
        assertEquals(setOf("x.txt", "x (2).txt", "x (3).txt"), tree(after).filesIn("to").map { it.name }.toSet())
        val (undone, renames) = after.undo(move)
        val tree = tree(undone)
        assertEquals("a" to "x.txt", tree.placeOf("1") to tree.file("1")?.name)
        assertEquals("b" to "x.txt", tree.placeOf("2") to tree.file("2")?.name)
        assertEquals(emptyList<CoreDriveRename>(), renames)
    }

    @Test
    fun undoingAMoveNumbersAnItemWhoseOldNameHasBeenTaken() {
        val (after, move) = listOf(folder("to"), file("1", name = "x.txt")).move(listOf("1"), "to")
        val (undone, renames) = (after + file("2", name = "x.txt")).undo(move)
        assertEquals("x (2).txt", tree(undone).file("1")?.name)
        assertEquals("1", renames.single().id)
    }

    @Test
    fun undoingAMoveLeavesWhatWasRenamedOrMovedOnSince() {
        val before = listOf(folder("to"), folder("later"), file("1", name = "x.txt"), file("2"), file("3", "to", "x.txt"))
        val (moved, move) = before.move(listOf("1", "2"), "to")
        val since = moved.with(moved.filter { it.id == "1" }.map { Queued(it.id, it.contentType, file("1", "to", "mine.txt").payload) })
            .move(listOf("2"), "later").first
        val tree = tree(since.undo(move).first)
        assertEquals("later", tree.placeOf("2"))
        assertEquals(null to "mine.txt", tree.placeOf("1") to tree.file("1")?.name)
    }

    @Test
    fun aMoveCannotBeUndoneOnceTheOldFolderOrTheItemsHaveGone() {
        val (after, move) = nested.move(listOf("inside"), "other")
        val noFolder = assertThrows(IllegalStateException::class.java) { after.filter { it.id != "child" }.undo(move) }
        assertEquals("The folder it came from is no longer there.", noFolder.message)
        val noItem = assertThrows(IllegalStateException::class.java) { after.filter { it.id != "inside" }.undo(move) }
        assertEquals("What was moved is no longer there.", noItem.message)
    }

    @Test
    fun theTotalOfASelectionCountsAFileOnce() {
        val tree = tree(listOf(folder("a"), file("in", "a", size = 100u), file("out", size = 200u)))
        val facts = DriveFacts.of(tree, setOf("a", "in", "out")).toMap()
        assertEquals("1 folder, 2 files", facts["Selected"])
        assertEquals("2 files, 300 B", facts["Total"])
    }

    @Test
    fun whatLeavesTheScreenIsNoLongerSelected() {
        val state = DriveUiState(tree = tree(nested), selected = setOf("top", "loose"))
        assertEquals(setOf("top", "loose"), state.listed().selected)
        assertEquals(setOf("loose"), state.copy(searchQuery = "loose").listed().selected)
        assertEquals(setOf("top"), state.copy(tree = tree(nested.filter { it.id != "loose" })).listed().selected)
    }
}
