package com.sealbook.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.model.ALL_NOTEBOOKS
import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_ID
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.NOTEBOOK_CONTENT_TYPE
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.model.NoteSort
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.note.NoteSaveState
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.offline.MemoryOfflineStore
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.rememberFilePicks
import com.sealbook.app.ui.notes.NotesScreen
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.viewmodel.NotesViewModel
import com.sealbook.app.viewmodel.PendingNoteOpen
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.LocalObject
import uniffi.sealbook_core.LocalVault
import uniffi.sealbook_core.trashWrite
import java.util.UUID

/** The view model against a real vault repository, offline, so every write stays in the queue to be read. */
@RunWith(AndroidJUnit4::class)
class NoteSavingInstrumentedTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store = MemoryOfflineStore()
    private val owner = ViewModelStore()
    private val session = Session(
        DeviceState(
            server = "https://127.0.0.1:1",
            username = "note-saving-test",
            accountId = "account",
            collectionId = "collection",
            deviceId = UUID.randomUUID().toString(),
            hpkeSk = "hpke",
            mldsaSeed = "mldsa",
            ed25519Sk = "ed25519",
        ),
        collectionKey = "",
        token = "",
    ).apply {
        offline = true
        offlineStore = store
    }
    private val vault get() = VaultStore.of(session)
    private lateinit var viewModel: NotesViewModel

    @Before
    fun open() {
        store.saveVault(vaultOf(note(BODY)))
        instrumentation.runOnMainSync {
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = NotesViewModel(session) as T
            }
            viewModel = ViewModelProvider.create(owner, factory)[NotesViewModel::class]
        }
        await("the vault to load") { stored() != null && !viewModel.uiState.value.isLoading }
    }

    @After
    fun close() {
        instrumentation.runOnMainSync { owner.clear() }
        VaultStore.release(session)
    }

    private fun note(body: String, title: String = "Title") =
        NoteSerialization.serializeNote(NoteDraft(title = title, body = body, createdAt = EARLIER), EARLIER)

    private fun vaultOf(payload: String, revision: ULong = 1uL) = LocalVault(
        version = 1u,
        latestRevision = revision,
        keyEpoch = 1uL,
        objects = listOf(
            LocalObject(ID, NOTE_CONTENT_TYPE, revision, false, payload),
            LocalObject(DEFAULT_NOTEBOOK_ID, NOTEBOOK_CONTENT_TYPE, 1uL, false, NoteSerialization.serializeNotebook("Notes")),
        ),
    )

    private fun stored(): Note? = viewModel.uiState.value.notes.firstOrNull { it.id == ID }
    private fun queued() = vault.queue.outbox.writes
    private fun savedBody(id: String = ID) = queued().firstOrNull { it.id == id }?.let { JSONObject(it.payload).getString("body") }
    private fun draftBody() = viewModel.uiState.value.draft?.body

    private fun onMain(block: NotesViewModel.() -> Unit) = instrumentation.runOnMainSync { viewModel.block() }
    private fun openNote() = onMain { openNote(stored()!!) }
    private fun type(body: String) = onMain { editDraft { it.copy(body = body) } }

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done()) {
            assertTrue("timed out waiting: $what", System.currentTimeMillis() < deadline)
            Thread.sleep(20)
        }
    }

    /** Longer than an autosave takes, for asserting that something does not happen. */
    private fun settle() = Thread.sleep(1_500)

    private fun changeElsewhere(payload: String, revision: ULong = 2uL) {
        vault.queue.setVault(vaultOf(payload, revision))
        vault.refresh()
    }

    private fun showScreen() = compose.setContent {
        val picks = rememberFilePicks(session = null, liveSession = { null }, currentRoute = { null }, openRoute = {})
        CompositionLocalProvider(LocalFilePicks provides picks) {
            SealbookTheme { NotesScreen(session, viewModel) }
        }
    }

    @Test
    fun aNoteAskedForFromHomeOpensAndTheOneLeftOpenIsSaved() {
        onMain { newNote(id = "other") }
        type("typed")
        PendingNoteOpen.id.value = ID
        showScreen()
        await("the note to open") { viewModel.uiState.value.openNoteId == ID }
        assertEquals("typed", savedBody("other"))
        assertNull(PendingNoteOpen.id.value)

        PendingNoteOpen.id.value = "gone"
        compose.waitUntil(10_000) { viewModel.uiState.value.errorMessage == "That note is no longer there." }
        assertEquals(ID, viewModel.uiState.value.openNoteId)
    }

    @Test
    fun theListIsSortedFromItsHeader() {
        // The choice outlasts the screen, and so an earlier run.
        onMain { setSort(NoteSort.UPDATED) }
        showScreen()
        compose.onNodeWithContentDescription("Sort notes: Recently updated").assertIsDisplayed()
        onMain { selectNotebook(DEFAULT_NOTEBOOK_ID) }
        compose.onNodeWithContentDescription("Sort notes: Recently updated").performClick()
        compose.onNodeWithText("Title Z to A").performClick()
        compose.onNodeWithContentDescription("Sort notes: Title Z to A").assertExists()
        assertEquals(NoteSort.TITLE_DESC, viewModel.uiState.value.sort)
        assertEquals(NoteSort.TITLE_DESC, NotesViewModel(session).uiState.value.sort)
    }

    private fun add(vararg objects: LocalObject) {
        vault.queue.setVault(vaultOf(note(BODY)).let { it.copy(objects = it.objects + objects) })
        vault.refresh()
        await("what was added") { viewModel.uiState.value.run { notes.size + notebooks.size } == objects.size + 2 }
    }

    private fun addNotebooks() = add(
        LocalObject(OUTER, NOTEBOOK_CONTENT_TYPE, 1uL, false, NoteSerialization.serializeNotebook("Outer")),
        LocalObject(INNER, NOTEBOOK_CONTENT_TYPE, 1uL, false, NoteSerialization.serializeNotebook("Inner", parentId = OUTER, moveParent = true)),
    )

    @Test
    fun goingBackClimbsOutOfOneNotebookAtATime() {
        addNotebooks()
        showScreen()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.onNodeWithText("Inner").assertDoesNotExist()
        compose.onNodeWithText("Outer").performClick()
        compose.onNodeWithText("Inner").performClick()
        assertEquals(INNER, viewModel.uiState.value.selectedNotebookId)

        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(OUTER, viewModel.uiState.value.selectedNotebookId)
        compose.onNodeWithText("Inner").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("All notes").assertIsDisplayed()
        assertEquals(ALL_NOTEBOOKS, viewModel.uiState.value.selectedNotebookId)
    }

    @Test
    fun aNotebooksNotesShowAsCardsWhenAskedTo() {
        // The choice outlasts the screen, and so an earlier run.
        onMain { setGrid(false) }
        showScreen()
        compose.onNodeWithContentDescription("Show as a grid").assertDoesNotExist()
        onMain { selectNotebook(DEFAULT_NOTEBOOK_ID) }
        compose.onNodeWithContentDescription("Show as a grid").performClick()
        compose.onNodeWithContentDescription("Show as a list").assertIsDisplayed()
        assertTrue(NotesViewModel(session).uiState.value.grid)

        hold("Title")
        compose.onNodeWithText("Duplicate").assertIsDisplayed()
        onMain { setGrid(false) }
    }

    @Test
    fun closingANoteReturnsToItsPlaceInTheList() {
        add(*Array(60) { LocalObject(UUID.randomUUID().toString(), NOTE_CONTENT_TYPE, 1uL, false, note("", title = "Note $it")) })
        showScreen()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Note 40"))
        fun place() = compose.onNodeWithText("Note 40").fetchSemanticsNode().positionInRoot
        val before = place()
        compose.onNodeWithText("Note 40").performClick()
        compose.onNodeWithContentDescription("Back to notes").performClick()
        compose.waitForIdle()
        assertEquals(before, place())
    }

    @Test
    fun aRowOpensFromTheVeryEdgeOfTheScreen() {
        showScreen()
        assertEquals(0f, compose.onNodeWithText("Title").fetchSemanticsNode().positionInRoot.x)
        compose.onNodeWithText("Title").performTouchInput { click(Offset(1f, centerY)) }
        await("the note to open") { viewModel.uiState.value.openNoteId == ID }
    }

    @Test
    fun aNoteIsMovedFromTheEditorsHeader() {
        addNotebooks()
        showScreen()
        openNote()
        compose.onNodeWithText("Notes").performClick()
        compose.onNodeWithText("Inner").performClick()
        await("the move") { queued().any { it.id == ID && JSONObject(it.payload).getString("notebookId") == INNER } }
        compose.onNodeWithText("Inner").assertIsDisplayed()
    }

    private fun hold(title: String) = compose.onNodeWithText(title).performTouchInput { longClick() }

    @Test
    fun holdingANoteInTheOverviewDuplicatesIt() {
        showScreen()
        hold("Title")
        compose.onNodeWithText("Duplicate").performClick()
        compose.waitUntil(10_000) { queued().isNotEmpty() }

        val copy = queued().single()
        assertTrue(copy.id != ID)
        assertEquals("Title copy", JSONObject(copy.payload).getString("title"))
        assertEquals(BODY, JSONObject(copy.payload).getString("body"))
        assertNull("the hold must not also open the note", viewModel.uiState.value.openNoteId)
    }

    @Test
    fun holdingANoteInANotebookOffersItsActions() {
        onMain { selectNotebook(DEFAULT_NOTEBOOK_ID) }
        showScreen()
        hold("Title")
        listOf("Duplicate", "Move").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Add note inside").assertDoesNotExist()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete note").assertIsDisplayed()
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil(10_000) { stored() == null }
        assertTrue(JSONObject(queued().single { it.id == ID }.payload).isTrashed())
    }

    @Test
    fun aNoteIsNotOfferedAPlaceUnderAnother() {
        addOther()
        onMain { selectNotebook(DEFAULT_NOTEBOOK_ID) }
        showScreen()
        compose.onAllNodesWithText("Title").onFirst().performTouchInput { longClick() }
        compose.onNodeWithText("Move").performClick()
        compose.onNodeWithText("Notebook").assertIsDisplayed()
        compose.onNodeWithText("Place under").assertDoesNotExist()
    }

    @Test
    fun aNoteAlreadyUnderAnotherCanBeTakenOut() {
        val child = NoteSerialization.serializeNote(NoteDraft(title = "Child", parentId = ID, createdAt = EARLIER), EARLIER)
        vault.queue.setVault(vaultOf(note(BODY)).let { it.copy(objects = it.objects + LocalObject(OTHER, NOTE_CONTENT_TYPE, 1uL, false, child)) })
        vault.refresh()
        await("the child") { viewModel.uiState.value.notes.any { it.id == OTHER } }
        onMain { selectNotebook(DEFAULT_NOTEBOOK_ID) }
        showScreen()
        hold("Child")
        compose.onNodeWithText("Move").performClick()
        compose.onNodeWithText("Top level").performClick()
        compose.waitUntil(10_000) { queued().isNotEmpty() }
        assertTrue(!JSONObject(queued().single { it.id == OTHER }.payload).has("parentId"))
    }

    @Test
    fun theBackGestureSavesTheNoteAndShowsTheList() {
        showScreen()
        openNote()
        compose.waitForIdle()
        type("typed")

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        await("the editor to close") { viewModel.uiState.value.openNoteId == null }
        await("the note to be saved") { savedBody() == "typed" }
    }

    @Test
    fun leavingTheScreenSavesWhatWasJustTyped() {
        openNote()
        type("typed")

        instrumentation.runOnMainSync { owner.clear() }

        await("the note to be saved") { savedBody() == "typed" }
    }

    @Test
    fun aChangeMadeElsewhereSurvivesTypingHere() {
        openNote()
        type("$BODY\nhere")
        changeElsewhere(note("elsewhere\n$BODY"))

        await("both changes to be saved") { savedBody() == "elsewhere\n$BODY\nhere" }
        assertEquals("elsewhere\n$BODY\nhere", draftBody())
    }

    @Test
    fun aChangeMadeElsewhereSurvivesFurtherTypingAfterASave() {
        openNote()
        type("$BODY\nhere")
        await("the first save") { savedBody() == "$BODY\nhere" }
        vault.queue.setVault(vaultOf(note("elsewhere\n$BODY\nhere"), 2uL))
        kotlinx.coroutines.runBlocking { vault.discardFailed(listOf(ID)) }
        onMain { editDraft { it.copy(body = it.body + " again") } }

        await("both changes to be saved") { savedBody() == "elsewhere\n$BODY\nhere again" }
    }

    @Test
    fun aNoteOnlyBeingReadShowsAChangeMadeElsewhereAndWritesNothing() {
        openNote()
        changeElsewhere(note("elsewhere"))
        await("the change to show") { draftBody() == "elsewhere" }

        onMain { closeNote() }

        settle()
        assertTrue(queued().isEmpty())
    }

    @Test
    fun theSameLineChangedInBothPlacesKeepsBoth() {
        openNote()
        type("first\nmine\nlast")
        changeElsewhere(note("first\ntheirs\nlast"))

        await("this device's version to be kept as a copy") {
            queued().any { it.id != ID && JSONObject(it.payload).getString("body") == "first\nmine\nlast" }
        }
        settle()
        assertEquals("first\ntheirs\nlast", draftBody())
        assertEquals(1, queued().count { it.id != ID })
    }

    @Test
    fun openingAndClosingANoteWritesNothing() {
        openNote()
        onMain { closeNote() }

        settle()
        assertTrue(queued().isEmpty())
    }

    @Test
    fun aNoteEmptiedStaysEmpty() {
        openNote()
        onMain { editDraft { it.copy(title = "", body = "") } }

        await("the empty note to be saved") { savedBody() == "" }
    }

    @Test
    fun aNewNoteLeftEmptyIsNotWritten() {
        onMain { newNote() }
        type("x")
        type("")
        onMain { closeNote() }

        settle()
        assertTrue(queued().isEmpty())
    }

    @Test
    fun aNoteFromANewerVersionOpensAndClosesUntouched() {
        val newer = JSONObject(note(BODY)).put("version", "9.0").toString()
        changeElsewhere(newer)
        await("the newer note") { stored()?.readable == false }
        openNote()
        type("typed")
        onMain { closeNote() }

        settle()
        assertNull(viewModel.uiState.value.openNoteId)
        assertTrue(queued().isEmpty())
    }

    @Test
    fun aNoteTooLargeToSaveIsNotDroppedOnTheWayOut() {
        openNote()
        val huge = "x".repeat(9 * 1024 * 1024)
        type(huge)
        onMain { closeNote() }

        assertNotNull(viewModel.uiState.value.draft)
        assertEquals(huge.length, draftBody()?.length)
    }

    @Test
    fun aSaveLeavesTheNoteClean() {
        openNote()
        type("typed ")

        await("the save to land") { savedBody() == "typed " && viewModel.uiState.value.saveState == NoteSaveState.Clean }
        settle()
        assertEquals("typed ", draftBody())
        assertEquals(1, queued().size)
    }

    @Test
    fun anUndoIsSavedAndGoesNoFurtherThanTheNoteAsOpened() {
        openNote()
        type("typed")
        await("the edit to be saved") { savedBody() == "typed" }

        onMain { undo() }

        assertEquals(BODY, draftBody())
        assertTrue(viewModel.uiState.value.canRedo)
        await("the undo to be saved") { savedBody() == BODY }
        onMain { undo() }
        assertEquals(BODY, draftBody())
    }

    @Test
    fun undoNeverTakesBackAChangeMadeElsewhere() {
        openNote()
        type("$BODY\nhere")
        changeElsewhere(note("elsewhere\n$BODY"))
        await("the changes to merge") { draftBody() == "elsewhere\n$BODY\nhere" }

        onMain { undo() }

        assertEquals("elsewhere\n$BODY\nhere", draftBody())
        assertEquals(false, viewModel.uiState.value.canUndo)
    }

    @Test
    fun followingALinkSavesThisNoteAndForgetsItsUndo() {
        addOther()
        openNote()
        type("typed")

        onMain { openLinkedNote("gone") }
        assertEquals(ID, viewModel.uiState.value.openNoteId)
        assertNotNull(viewModel.uiState.value.errorMessage)

        onMain { openLinkedNote(OTHER) }
        assertEquals("other", draftBody())
        onMain { undo() }
        assertEquals("other", draftBody())
        await("the first note to be saved") { savedBody() == "typed" }
    }

    private fun addOther() {
        vault.queue.setVault(vaultOf(note(BODY)).let { it.copy(objects = it.objects + LocalObject(OTHER, NOTE_CONTENT_TYPE, 1uL, false, note("other"))) })
        vault.refresh()
        await("the other note") { viewModel.uiState.value.notes.any { it.id == OTHER } }
    }

    private fun trashed(payload: String) = trashWrite(CorePayloadKind.NOTE, payload, EARLIER)
    private fun JSONObject.isTrashed() = has("trashedAt")

    @Test
    fun whatWasTypedGoesIntoTheTrashWithANoteTrashedElsewhere() {
        openNote()
        type("$BODY\nhere")
        changeElsewhere(trashed(note("elsewhere\n$BODY")))

        await("the text to be saved") { savedBody() == "elsewhere\n$BODY\nhere" }
        assertTrue("it stays in the trash", JSONObject(queued().single().payload).isTrashed())
        assertNull(viewModel.uiState.value.openNoteId)
    }

    @Test
    fun aLineChangedInBothPlacesIsKeptOutsideTheTrash() {
        openNote()
        type("first\nmine\nlast")
        changeElsewhere(trashed(note("first\ntheirs\nlast")))

        await("the copy") { queued().isNotEmpty() }
        settle()
        val copy = queued().single()
        assertTrue(copy.id != ID)
        assertEquals("first\nmine\nlast", JSONObject(copy.payload).getString("body"))
        assertTrue(!JSONObject(copy.payload).isTrashed())
    }

    @Test
    fun aNoteDeletedForGoodWhileBeingEditedIsKept() {
        openNote()
        type("typed")
        vault.queue.setVault(vaultOf(note(BODY), 2uL).let { v -> v.copy(objects = v.objects.filter { it.id != ID }) })
        vault.refresh()

        await("the note to be written again") { savedBody() == "typed" }
    }

    @Test
    fun aNoteOnlyBeingReadIsNotKeptFromTheTrash() {
        openNote()
        changeElsewhere(trashed(note(BODY)))
        await("the note to close") { viewModel.uiState.value.openNoteId == null }

        settle()
        assertTrue(queued().isEmpty())
    }

    @Test
    fun deletingANoteHereTakesTheLastWordsAlong() {
        openNote()
        type("typed")
        onMain { deleteNote(stored()!!) }

        await("the text to be saved") { savedBody() == "typed" }
        settle()
        assertTrue(JSONObject(queued().single().payload).isTrashed())
    }

    @Test
    fun goingBackRetracesTheNotesFollowed() {
        addOther()
        openNote()
        type("typed")
        onMain { openLinkedNote(OTHER) }
        await("the first note to be saved") { stored()?.body == "typed" }
        onMain { openLinkedNote(OTHER) }

        onMain { goBack() }
        assertEquals("typed", draftBody())
        onMain { goBack() }
        assertNull(viewModel.uiState.value.openNoteId)

        openNote()
        onMain { openLinkedNote(OTHER) }
        onMain { closeNote() }
        assertNull(viewModel.uiState.value.openNoteId)
        openNote()
        onMain { goBack() }
        assertNull("a closed trail is forgotten", viewModel.uiState.value.openNoteId)
    }

    private companion object {
        const val ID = "11111111-1111-4111-8111-111111111111"
        const val OTHER = "22222222-2222-4222-8222-222222222222"
        const val OUTER = "33333333-3333-4333-8333-333333333333"
        const val INNER = "44444444-4444-4444-8444-444444444444"
        const val EARLIER = "2026-01-01T00:00:00Z"
        const val BODY = "first\nmiddle\nlast"
    }
}
