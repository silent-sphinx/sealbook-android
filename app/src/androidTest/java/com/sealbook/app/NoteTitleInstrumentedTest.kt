package com.sealbook.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.note.NoteSaveState
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.rememberFilePicks
import com.sealbook.app.ui.notes.NoteEditorScreen
import com.sealbook.app.ui.theme.SealbookTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A long title wraps, but is still one line of text that leads into the body. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class NoteTitleInstrumentedTest {

    @get:Rule
    val compose = createComposeRule()

    private var draft by mutableStateOf(NoteDraft(title = SHORT, body = BODY))

    private fun show(title: String) {
        draft = draft.copy(title = title)
        compose.setContent {
            val picks = rememberFilePicks(session = null, liveSession = { null }, currentRoute = { null }, openRoute = {})
            CompositionLocalProvider(LocalFilePicks provides picks) {
                SealbookTheme {
                    NoteEditorScreen(
                        draft = draft,
                        noteId = "note",
                        notebooks = emptyList(),
                        notes = emptyList(),
                        saveState = NoteSaveState.Clean,
                        queuedLocally = false,
                        refusal = null,
                        errorMessage = null,
                        warningMessage = null,
                        onEdit = { draft = it(draft) },
                        onClose = {},
                        onSave = {},
                        onDelete = {},
                        onDismissError = {},
                    )
                }
            }
        }
    }

    private fun field(text: String) = compose.onNode(hasSetTextAction() and hasText(text))

    @Test
    fun aLongTitleWraps() {
        show(SHORT)
        val oneLine = field(SHORT).getUnclippedBoundsInRoot().height
        field(SHORT).performTextReplacement(LONG)
        assertTrue(field(LONG).getUnclippedBoundsInRoot().height > oneLine * 1.5f)
    }

    @Test
    fun aPastedLineBreakBecomesASpace() {
        show(SHORT)
        field(SHORT).performTextReplacement("one\ntwo")
        compose.waitForIdle()
        assertEquals("one two", draft.title)
    }

    @Test
    fun theKeyboardsNextGoesToTheBody() {
        show(LONG)
        field(LONG).performClick()
        field(LONG).performImeAction()
        field(BODY).assertIsFocused()
    }

    @Test
    fun enterGoesToTheBody() = keyGoesToTheBody(Key.Enter)

    @Test
    fun tabGoesToTheBody() = keyGoesToTheBody(Key.Tab)

    private fun keyGoesToTheBody(key: Key) {
        show(LONG)
        field(LONG).performClick()
        field(LONG).performKeyInput { pressKey(key) }
        field(BODY).assertIsFocused()
        assertEquals(LONG, draft.title)
        assertEquals(BODY, draft.body)
    }

    private companion object {
        const val SHORT = "Short"
        const val LONG = "A title that is much too long to fit across the width of a phone in one line"
        const val BODY = "Body text"
    }
}
