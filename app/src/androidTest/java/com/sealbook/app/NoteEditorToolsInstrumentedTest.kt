package com.sealbook.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.note.NoteHistory
import com.sealbook.app.data.note.NoteSaveState
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.rememberFilePicks
import com.sealbook.app.ui.notes.NoteEditorScreen
import com.sealbook.app.ui.theme.SealbookTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Following links, undoing and finding, by the taps and keys that do them. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class NoteEditorToolsInstrumentedTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var draft by mutableStateOf(NoteDraft())
    private var canUndo by mutableStateOf(false)
    private var canRedo by mutableStateOf(false)
    private val history = NoteHistory()
    private var time = 0L
    private var linkedNote: String? = null
    private var openedNote: String? = null
    private var notes = emptyList<Note>()
    private var error: String? = null

    private fun show(body: String, readOnly: Boolean = false) {
        draft = NoteDraft(title = "Title", body = body)
        fun put(next: NoteDraft?) {
            if (next != null) draft = next
            canUndo = history.canUndo
            canRedo = history.canRedo
        }
        compose.setContent {
            val picks = rememberFilePicks(session = null, liveSession = { null }, currentRoute = { null }, openRoute = {})
            CompositionLocalProvider(LocalFilePicks provides picks) {
                SealbookTheme {
                    NoteEditorScreen(
                        draft = draft,
                        noteId = "note",
                        notebooks = emptyList(),
                        notes = notes,
                        saveState = NoteSaveState.Clean,
                        queuedLocally = false,
                        refusal = null,
                        errorMessage = null,
                        warningMessage = null,
                        onEdit = { change ->
                            val next = change(draft)
                            time += 10_000
                            history.record(draft, next, time)
                            put(next)
                        },
                        onClose = {},
                        onSave = {},
                        onDelete = {},
                        onDismissError = {},
                        readOnly = readOnly,
                        canUndo = canUndo,
                        canRedo = canRedo,
                        onUndo = { put(history.undo(draft)) },
                        onRedo = { put(history.redo(draft)) },
                        onOpenLinkedNote = { linkedNote = it },
                        onError = { error = it },
                        onOpenNote = { openedNote = it.id },
                    )
                }
            }
        }
    }

    private fun field(text: String) = compose.onNode(hasSetTextAction() and hasText(text, substring = true))
    private fun button(label: String) = compose.onNodeWithContentDescription(label)

    private fun SemanticsNodeInteraction.tapOn(word: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        val at = layouts.single().run { getBoundingBox(layoutInput.text.text.indexOf(word)).center }
        performTouchInput { click(at) }
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteraction.selection(): TextRange? =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.TextSelectionRange)

    @Test
    fun aTapOnALinkAsksAndLeavesTheKeyboardAway() {
        show("$LINK\n\nafter")
        field(LINK).tapOn("docs")
        compose.onNodeWithText("Open this link?").assertIsDisplayed()
        compose.onNodeWithText("example.com").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        field(LINK).assertIsNotFocused()
    }

    @Test
    fun aTapInTheSpacePastALinkIsNotOnIt() {
        show("x https://a.b\n\nafter")
        field("https").performTouchInput { click(androidx.compose.ui.geometry.Offset(width - 5f, 20f)) }
        compose.onNodeWithText("Open this link?").assertDoesNotExist()
        field("https").assertIsFocused()
    }

    @Test
    fun aLinkOnTheLineBeingEditedTakesTheCursor() {
        show(LINK)
        field(LINK).tapOn("read")
        field(LINK).tapOn("docs")
        compose.onNodeWithText("Open this link?").assertDoesNotExist()
        field(LINK).assertIsFocused()
    }

    @Test
    fun aLinkToANoteOpensIt() {
        show("see [plan](sealbook:note/abc-1)", readOnly = true)
        compose.onNodeWithText("plan", substring = true).tapOn("plan")
        assertEquals("abc-1", linkedNote)
    }

    @Test
    fun aLinkThatIsNotSafeIsRefused() {
        show("see [plan](javascript:alert)")
        field("plan").tapOn("plan")
        compose.onNodeWithText("Open this link?").assertDoesNotExist()
        assertEquals("Only web and mail links can be opened.", error)
        assertNull(linkedNote)
    }

    @Test
    fun typingOnTheOneLineBetweenTwoTablesKeepsBoth() {
        val table = "| a | b |\n| --- | --- |\n| 1 | 2 |"
        show("$table\n\n$table")
        // After the title, the place above the first table, and its cells.
        compose.onAllNodes(hasSetTextAction())[6].performClick()
        for (letter in listOf("h", "i")) {
            compose.onNode(isFocused()).performTextInput(letter)
            compose.waitForIdle()
        }
        assertEquals("$table\n\nhi\n\n$table", draft.body)
    }

    @Test
    fun aLinkInATableOpensToo() {
        show("| a |\n| --- |\n| $LINK |")
        field(LINK).tapOn("docs")
        compose.onNodeWithText("Open this link?").assertIsDisplayed()
    }

    @Test
    fun aNoteIsPickedToLinkTo() {
        notes = listOf(Note(id = "p", title = "The plan"), Note(id = "q", title = "Shopping"))
        show("see ")
        field("see").performClick()
        field("see").performTextInputSelection(TextRange(4))
        button("Link").performClick()
        compose.onNodeWithText("Shopping").assertIsDisplayed()
        button("Address or note title").performTextInput("PLAN")
        compose.onNodeWithText("Shopping").assertDoesNotExist()
        compose.onNodeWithText("The plan").performClick()
        compose.waitForIdle()
        assertEquals("see [The plan](sealbook:note/p)", draft.body)
        assertEquals(TextRange(draft.body.length), field("see").selection())
    }

    @Test
    fun aLinkIsChangedAndTakenOff() {
        show(LINK)
        field("docs").tapOn("read")
        field("docs").performTextInputSelection(TextRange(8))
        button("Link").performClick()
        button("Address or note title").performTextReplacement("example.org")
        button("Address or note title").performImeAction()
        compose.waitForIdle()
        assertEquals("read [the docs](https://example.org/) today", draft.body)

        field("docs").performTextInputSelection(TextRange(8))
        button("Link").performClick()
        compose.onNodeWithText("Remove link").performClick()
        compose.waitForIdle()
        assertEquals("read the docs today", draft.body)
    }

    @Test
    fun theNotesThatLinkHereAreBelowTheText() {
        notes = listOf(Note(id = "p", title = "The plan", body = "[x](sealbook:note/note)"), Note(id = "q", title = "Shopping"))
        show("text")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("The plan").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Linked from").assertIsDisplayed()
        compose.onNodeWithText("Shopping").assertDoesNotExist()
        compose.onNodeWithText("The plan").performClick()
        assertEquals("p", openedNote)
    }

    @Test
    fun aListItemMovesInAndOut() {
        show("- a\n- b")
        button("Move item in").assertDoesNotExist()
        field("- a").performClick()
        field("- a").performTextInputSelection(TextRange(7))
        button("Move item in").performClick()
        compose.waitForIdle()
        assertEquals("- a\n  - b", draft.body)
        assertEquals(TextRange(9), field("- a").selection())
        button("Move item out").performClick()
        compose.waitForIdle()
        assertEquals("- a\n- b", draft.body)

        compose.onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
        compose.waitForIdle()
        assertEquals("- a\n  - b", draft.body)
        compose.onNode(isFocused()).performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        compose.waitForIdle()
        assertEquals("- a\n- b", draft.body)
        field("- a").assertIsFocused()
    }

    @Test
    fun undoAndRedoMoveTheCursorToTheChange() {
        show("one two")
        button("Undo").assertDoesNotExist()
        field("one").performClick()
        field("one").performTextInputSelection(TextRange(3))
        field("one").performTextInput("X")
        assertEquals("oneX two", draft.body)
        field("one").performTextInputSelection(TextRange(8))

        button("Undo").performClick()
        compose.waitForIdle()
        assertEquals("one two", draft.body)
        assertEquals(TextRange(3), field("one").selection())
        button("Undo").assertIsNotEnabled()

        button("Redo").performClick()
        compose.waitForIdle()
        assertEquals("oneX two", draft.body)
        assertEquals(TextRange(4), field("one").selection())
        field("one").assertIsFocused()
    }

    @Test
    fun undoReachesAnotherPartOfTheNote() {
        show("above\n\n| a |\n| --- |\n| b |\n\nbelow")
        field("below").performClick()
        field("below").performTextInputSelection(TextRange(6))
        field("below").performTextInput("X")
        field("above").performClick()
        button("Undo").performClick()
        compose.waitForIdle()
        assertEquals("above\n\n| a |\n| --- |\n| b |\n\nbelow", draft.body)
        field("below").assertIsFocused()
    }

    @Test
    fun aHardwareKeyboardUndoesTheNote() {
        show("one")
        field("one").performClick()
        field("one").performTextInputSelection(TextRange(3))
        field("one").performTextInput("X")
        compose.onNode(isFocused()).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        compose.waitForIdle()
        assertEquals("one", draft.body)
        compose.onNode(isFocused()).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) } }
        compose.waitForIdle()
        assertEquals("oneX", draft.body)
    }

    @Test
    fun findGoesToEachMatchInTurn() {
        val filler = (1..80).joinToString("\n\n") { "line $it" }
        show("a needle\n\n$filler\n\n| a | b |\n| --- | --- |\n| 1 | cell NEEDLE |\n\n$filler")
        compose.onNodeWithText("cell NEEDLE").assertIsNotDisplayed()
        openFind()
        compose.onNode(isFocused()).performTextInput("needle")
        compose.onNodeWithText("1 of 2").assertIsDisplayed()

        button("Next match").performClick()
        compose.onNodeWithText("2 of 2").assertIsDisplayed()
        compose.onNodeWithText("cell NEEDLE").assertIsDisplayed()

        compose.onNode(hasSetTextAction() and hasText("needle")).performImeAction()
        compose.onNodeWithText("1 of 2").assertIsDisplayed()
        compose.onNodeWithText("cell NEEDLE").assertIsNotDisplayed()
        button("Previous match").performClick()
        compose.onNodeWithText("cell NEEDLE").assertIsDisplayed()

        compose.onNode(hasSetTextAction() and hasText("needle")).performTextInput("zz")
        compose.onNodeWithText("No matches").assertIsDisplayed()
        button("Next match").assertIsNotEnabled()
    }

    @Test
    fun aMatchStaysInSightWhenTheKeyboardComesUp() {
        val filler = (1..80).joinToString("\n\n") { "line $it" }
        show("$filler\n\n| a |\n| --- |\n| needle |\n\n$filler")
        openFind()
        val find = compose.onNode(isFocused())
        find.performTextInput("needle")
        val cell = compose.onNode(hasSetTextAction() and hasText("needle") and !hasContentDescription("Find in note"))
        compose.waitUntil(10_000) { imeHeight() > 0 }
        compose.waitForIdle()
        val top = compose.activity.window.decorView.height - imeHeight()
        assertTrue(cell.fetchSemanticsNode().boundsInWindow.run { bottom <= top && height > 0 })
    }

    private fun imeHeight(): Int = compose.runOnUiThread {
        ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
    }

    @Test
    fun backClosesFindBeforeTheNote() {
        show("text", readOnly = true)
        openFind()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithContentDescription("Find in note").assertDoesNotExist()
        compose.onNodeWithText("text").assertIsDisplayed()
    }

    @Test
    fun aLinksHiddenAddressLeavesNoGap() {
        val address = "https://example.com/" + "a".repeat(200)
        show("read [the docs]($address) today")
        val layouts = mutableListOf<TextLayoutResult>()
        field("docs").fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        val layout = layouts.single()
        val text = layout.layoutInput.text.text
        assertEquals(
            layout.getBoundingBox(text.indexOf("docs") + 3).right,
            layout.getBoundingBox(text.indexOf(" today")).left,
            1f,
        )
        assertEquals(1, layout.lineCount)
    }

    @Test
    fun theLastLetterOfALinkOpensItAndTheSpaceAfterDoesNot() {
        show(LINK)
        fun tap(find: TextLayoutResult.(String) -> androidx.compose.ui.geometry.Offset) {
            val layouts = mutableListOf<TextLayoutResult>()
            field(LINK).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
            val at = layouts.single().run { find(layoutInput.text.text) }
            field(LINK).performTouchInput { click(at) }
            compose.waitForIdle()
        }
        tap { getBoundingBox(it.indexOf("docs") + 3).run { center.copy(x = right - 1) } }
        compose.onNodeWithText("Open this link?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        tap { getBoundingBox(it.indexOf("the")).run { center.copy(x = left + 1) } }
        compose.onNodeWithText("Open this link?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        tap { getBoundingBox(it.indexOf(" today")).run { center.copy(x = left + 1) } }
        compose.onNodeWithText("Open this link?").assertDoesNotExist()
    }

    @Test
    fun replaceGoesThroughTheMatches() {
        show("tea, tea\n\n| a |\n| --- |\n| tea |\n\n**te**a")
        openFind("Find and replace")
        compose.onNodeWithText("Replace").assertIsNotEnabled()
        button("Find in note").performTextInput("tea")
        button("Replace with").performTextInput("teas")
        compose.onNodeWithText("Replace").performClick()
        compose.waitForIdle()
        assertEquals("teas, tea\n\n| a |\n| --- |\n| tea |\n\n**te**a", draft.body)
        compose.onNodeWithText("2 of 4").assertIsDisplayed()

        button("Previous match").performClick()
        button("Previous match").performClick()
        compose.onNodeWithText("4 of 4").assertIsDisplayed()
        compose.onNodeWithText("Replace").performClick()
        compose.onNodeWithText("Formatted, skipped").assertIsDisplayed()
        compose.onNodeWithText("1 of 4").assertIsDisplayed()

        button("Replace with").performTextReplacement("milk")
        compose.onNodeWithText("All").performClick()
        compose.waitForIdle()
        assertEquals("milks, milk\n\n| a |\n| --- |\n| milk |\n\n**te**a", draft.body)
        compose.onNodeWithText("Replaced 3, skipped 1 with formatting").assertIsDisplayed()

        button("Undo").performClick()
        compose.waitForIdle()
        assertEquals("teas, tea\n\n| a |\n| --- |\n| tea |\n\n**te**a", draft.body)
        compose.onNodeWithText("Replaced 3, skipped 1 with formatting").assertDoesNotExist()
    }

    @Test
    fun aNoteThatCannotBeChangedOffersNoReplace() {
        show("text", readOnly = true)
        button("More options").performClick()
        compose.onNodeWithText("Find in note").assertIsDisplayed()
        compose.onNodeWithText("Find and replace").assertDoesNotExist()
    }

    private fun openFind(item: String = "Find in note") {
        button("More options").performClick()
        compose.onNodeWithText(item).performClick()
        compose.waitForIdle()
    }

    private companion object {
        const val LINK = "read [the docs](https://example.com/a) today"
    }
}
