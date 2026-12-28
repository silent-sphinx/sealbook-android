package com.sealbook.app

import android.view.WindowManager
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
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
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
import com.sealbook.app.data.note.NoteTables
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

/** Formatting, following links, undoing and finding, by the taps and keys that do them. */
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
        button("Insert").performClick()
        compose.onNodeWithText("Link").performClick()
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
    fun aLitButtonSwitchesItsFormatOff() {
        show("- a **b**")
        button("Bulleted list").assertIsOff()
        field("a").performClick()
        button("Bulleted list").assertIsOn().performClick()
        compose.waitForIdle()
        assertEquals("a **b**", draft.body)
        button("Bulleted list").assertIsOff()

        field("a").performTextInputSelection(TextRange(2, 7))
        button("Italic").assertIsOff()
        button("Bold").assertIsOn().performClick()
        compose.waitForIdle()
        assertEquals("a b", draft.body)
        button("Bold").assertIsOff()
    }

    @Test
    fun theStyleMenuShowsAndChangesTheLine() {
        show("# Plan")
        fun pick(style: String) {
            button("Text style").performClick()
            compose.onNodeWithText(style).performClick()
            compose.waitForIdle()
        }
        field("Plan").performClick()
        button("Text style").performClick()
        compose.onNodeWithText("Heading 1").assertIsSelected()
        // The button that opened a menu closes it.
        button("Text style").performClick()
        compose.onNodeWithText("Heading 1").assertDoesNotExist()

        pick("Quote")
        assertEquals("> Plan", draft.body)
        pick("Quote")
        assertEquals("Plan", draft.body)
        pick("Code block")
        assertEquals("```\nPlan\n```", draft.body)
        pick("Text")
        assertEquals("Plan", draft.body)
        field("Plan").assertIsFocused()
    }

    @Test
    fun aTableFromTheSlashMenuTakesTheCursor() {
        show("text\n\n")
        field("text").performTextInputSelection(TextRange(6))
        field("text").performTextInput("/tab")
        compose.onNodeWithText("Two columns to start").performClick()
        compose.waitForIdle()
        assertEquals("text\n\n${NoteTables.TEMPLATE}", draft.body)
        compose.onNodeWithText("Row").assertIsDisplayed()
        compose.onNode(isFocused()).performTextInput("one")
        compose.waitForIdle()
        assertEquals("| one |  |", draft.body.lines()[2])
    }

    @Test
    fun aNewTableTakesTheCursorFromAnEmptyOne() {
        val empty = NoteTables.TEMPLATE
        show("$empty\n\ntext\n\n")
        field("text").performTextInputSelection(TextRange(7))
        field("text").performTextInput("/tab")
        compose.onNodeWithText("Two columns to start").performClick()
        compose.waitForIdle()
        compose.onNode(isFocused()).performTextInput("one")
        compose.waitForIdle()
        assertEquals("$empty\n\ntext\n\n${empty.replaceFirst("|  |", "| one |")}", draft.body)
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
    fun theBarInACellChangesThatCell() {
        show("before\n\n| a | b |\n| --- | --- |\n| one two | three |\n\nafter")
        fun row() = draft.body.also { assertTrue(it, it.startsWith("before\n\n| a | b |\n") && it.endsWith(" |\n\nafter")) }.lines()[4]
        field("after").performClick()
        field("one two").performClick()
        field("one two").performTextInputSelection(TextRange(4, 7))
        button("Bold").assertIsOff().performClick()
        compose.waitForIdle()
        assertEquals("| one **two** | three |", row())

        button("Bold").assertIsOn()
        button("Link").performClick()
        button("Address or note title").performTextInput("example.org")
        button("Address or note title").performImeAction()
        compose.waitForIdle()
        assertEquals("| one **[two](https://example.org/)** | three |", row())

        field("three").performClick()
        compose.onNode(isFocused()).performTextInput("x")
        compose.waitForIdle()
        assertEquals("| one **[two](https://example.org/)** | ${if ("xthree" in row()) "xthree" else "threex"} |", row())
    }

    @Test
    fun theTableMenusFollowTheCell() {
        show("| a | b |\n| --- | --- |\n| one | two |")
        fun pick(menu: String, choice: SemanticsNodeInteraction) {
            compose.onNodeWithText(menu).performClick()
            choice.performClick()
            compose.waitForIdle()
        }
        fun layout() = NoteTables.read(draft.body)!!.layout
        field("two").performClick()
        pick("Column", button("Align right"))
        pick("Cell", button("Red"))
        pick("Row", button("Tall"))
        assertEquals(mapOf("1.1" to "red"), layout().fills)
        assertEquals(mapOf(1 to 72), layout().heights)

        pick("Row", compose.onNodeWithText("Insert row above"))
        assertEquals(listOf("| a | b |", "| --- | ---: |", "|  |  |", "| one | two |"), draft.body.lines().take(4))
        assertEquals(mapOf("2.1" to "red"), layout().fills)
        field("two").assertIsFocused()
        pick("Row", compose.onNodeWithText("Delete row"))
        assertEquals("|  |  |", draft.body.lines()[2])

        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Cell").assertDoesNotExist()
        field("a").performClick()
        compose.onNodeWithText("Row").performClick()
        compose.onNodeWithText("Delete row").assertIsNotEnabled()
        button("Table options").performClick()
        compose.onNodeWithText("Delete table").performClick()
        compose.waitForIdle()
        assertEquals("", draft.body)
    }

    @Test
    fun aWideTableKeepsTheCellBeingTypedInInSight() {
        val columns = listOf("Name", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        fun row(cell: (String) -> String) = columns.joinToString(" | ", "| ", " |", transform = cell)
        show(listOf(row { it }, row { "---" }, row { "$it shift" }).joinToString("\n"))
        fun edges(column: String) = field("$column shift").fetchSemanticsNode().run { positionInRoot.x to positionInRoot.x + size.width }
        fun enter(column: String) {
            field("$column shift").performSemanticsAction(SemanticsActions.RequestFocus)
            compose.waitForIdle()
        }
        val screen = compose.onRoot().fetchSemanticsNode().size.width
        val name = edges("Name")
        assertTrue(edges("Saturday").second > screen)

        enter("Saturday")
        assertTrue(edges("Saturday").second <= screen)
        assertEquals("the first column stays", name, edges("Name"))
        assertTrue("under the first column", edges("Monday").first < name.second)

        enter("Monday")
        assertTrue(edges("Monday").first > name.second)
        assertEquals(name, edges("Name"))
    }

    @Test
    fun aTableIsAsFarFromTheTextOnBothSides() {
        show("above\n\n| head |\n| --- |\n| cell |\n\nbelow")
        fun line(word: String): ClosedFloatingPointRange<Float> {
            val layouts = mutableListOf<TextLayoutResult>()
            val node = field(word).fetchSemanticsNode()
            node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
            val at = layouts.single().run { getLineForOffset(layoutInput.text.text.indexOf(word)).let { getLineTop(it)..getLineBottom(it) } }
            return node.positionInRoot.y + at.start..node.positionInRoot.y + at.endInclusive
        }
        val density = compose.activity.resources.displayMetrics.density
        // A cell's own padding is on both sides of its text.
        assertEquals(12f + 8f, (line("head").start - line("above").endInclusive) / density, 1f)
        assertEquals(12f + 8f, (line("below").start - line("cell").endInclusive) / density, 1f)
    }

    @Test
    fun anOpenMenuLeavesTheCellInSight() {
        val rows = (1..12).joinToString("\n") { "| row $it | $it |" }
        show("| a | b |\n| --- | --- |\n$rows")
        typeIn(field("row 12"))
        compose.onNodeWithText("Row").performClick()
        compose.waitForIdle()
        val cell = field("row 12").assertIsDisplayed().fetchSemanticsNode()
        val menu = compose.onNodeWithText("Insert row above").fetchSemanticsNode()
        assertTrue(cell.positionOnScreen.y + cell.size.height <= menu.positionOnScreen.y)
    }

    @Test
    fun theSlashMenuLeavesItsLineInSight() {
        val lines = List(8) { "line $it" } + "" + List(8) { "line ${8 + it}" }
        show(lines.joinToString("\n"))
        typeIn(field("line 0"))
        for (at in listOf(0, 8, lines.lastIndex)) {
            val before = lines.take(at).sumOf { it.length + 1 }
            val body = (lines.take(at) + "/" + lines.drop(at + 1)).joinToString("\n")
            compose.runOnIdle { draft = draft.copy(body = body) }
            field("line 1").performTextInputSelection(TextRange(before + 1))
            compose.waitForIdle()

            val menu = compose.onNode(isRoot() and hasAnyDescendant(hasText("Plain paragraph"))).fetchSemanticsNode()
            val text = field("line 1").fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            text.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
            val line = layouts.single().run { getLineForOffset(before).let { getLineTop(it)..getLineBottom(it) } }
            val top = text.positionOnScreen.y + line.start
            val bottom = text.positionOnScreen.y + line.endInclusive
            val over = menu.positionOnScreen.y + menu.size.height <= top
            val under = menu.positionOnScreen.y >= bottom
            assertTrue("line $at from $top to $bottom, menu from ${menu.positionOnScreen.y}, ${menu.size}", over || under)
            val header = compose.onNodeWithContentDescription("Back to notes").fetchSemanticsNode()
            assertTrue("line $at", menu.positionOnScreen.y >= header.positionOnScreen.y + header.size.height)
        }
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

    /** Puts the cursor in [field], on a page as short as the keyboard leaves it in the app's own activity. */
    private fun typeIn(field: SemanticsNodeInteraction) {
        compose.runOnUiThread { compose.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
        field.performScrollTo().performClick()
        compose.waitUntil(10_000) { imeHeight() > 0 }
        compose.waitForIdle()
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
