package com.sealbook.app

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_ID
import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_NAME
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.note.NoteSaveState
import com.sealbook.app.data.note.PhotoPreview
import com.sealbook.app.ui.components.FilePicks
import com.sealbook.app.ui.components.HeldPick
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.PickLaunchers
import com.sealbook.app.ui.components.PickSlot
import com.sealbook.app.ui.notes.NoteEditorScreen
import com.sealbook.app.ui.notes.PhotoTarget
import com.sealbook.app.ui.theme.SealbookTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.sealbook_core.CoreNoteAttachment
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections

/** Photos shown in an open note, with the downloads and the upload faked. */
@RunWith(AndroidJUnit4::class)
class NotePhotosInstrumentedTest {

    @get:Rule
    val compose = createComposeRule()

    private var draft by mutableStateOf(NoteDraft())
    private val held = mutableStateOf<HeldPick?>(null)
    private val loaded: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val picture = picture()
    private var finishUpload: ((String, String) -> Unit)? = null

    private fun picture(): ByteArray {
        val bitmap = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(90, 140, 200)) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun attachment(id: String, thumbnail: Boolean = true, displayWidth: UInt? = null) = CoreNoteAttachment(
        id = id,
        filename = "$id.jpg",
        mimeType = "image/jpeg",
        byteSize = picture.size.toULong(),
        width = 1200u,
        height = 800u,
        adk = "",
        contentHash = "",
        chunkSize = 1u,
        chunkCount = 1u,
        displayWidth = displayWidth,
        thumbnail = if (thumbnail) PhotoPreview.make(picture)!!.thumbnail else null,
        extra = "{}",
    )

    private fun <I> launcher() = object : ActivityResultLauncher<I>() {
        override val contract: ActivityResultContract<I, *> get() = error("not used")
        override fun launch(input: I, options: ActivityOptionsCompat?) = Unit
        override fun unregister() = Unit
    }

    private val session = Session(
        state = DeviceState(
            server = "https://vault.invalid",
            username = "test",
            accountId = "account",
            collectionId = "c",
            deviceId = "d",
            hpkeSk = "",
            mldsaSeed = "",
            ed25519Sk = "",
        ),
        collectionKey = "",
        token = "",
    )

    private fun show(note: NoteDraft, load: (CoreNoteAttachment) -> ByteArray = { picture }) {
        draft = note
        val picks = FilePicks(
            held,
            PickLaunchers(launcher(), launcher(), launcher(), launcher(), launcher(), launcher(), launcher()),
            liveSession = { session },
            currentRoute = { "notes" },
        )
        compose.setContent {
            CompositionLocalProvider(LocalFilePicks provides picks) {
                SealbookTheme(dark = true) {
                    NoteEditorScreen(
                        draft = draft,
                        noteId = NOTE,
                        notebooks = listOf(Notebook(DEFAULT_NOTEBOOK_ID, DEFAULT_NOTEBOOK_NAME)),
                        notes = emptyList(),
                        saveState = NoteSaveState.Clean,
                        queuedLocally = false,
                        refusal = null,
                        errorMessage = null,
                        warningMessage = null,
                        onEdit = { change -> draft = change(draft) },
                        onClose = {},
                        onSave = {},
                        onDelete = {},
                        onDismissError = {},
                        onAddPhoto = { _, _, _, added -> finishUpload = added },
                        loadPhoto = {
                            loaded += it.id
                            load(it)
                        },
                    )
                }
            }
        }
    }

    @Test
    fun aPhotoShowsAtItsSavedWidthAndOpens() {
        show(NoteDraft("Trip", "Before\n\n![beach](attachment:a)\n\nAfter", attachments = listOf(attachment("a", displayWidth = 200u))))

        compose.onNodeWithContentDescription("beach").assertIsDisplayed().assertWidthIsEqualTo(200.dp)
        compose.waitUntil(WAIT_MS) { loaded == listOf("a") }

        compose.onNodeWithContentDescription("beach").performClick()
        compose.onNodeWithContentDescription("Close photo").assertIsDisplayed()
    }

    @Test
    fun aPhotoOutOfSightIsNotDownloadedUntilItIsScrolledTo() {
        val text = List(80) { "Line $it" }.joinToString("\n")
        show(NoteDraft("Long", "$text\n\n![far](attachment:far)", attachments = listOf(attachment("far"))))
        Thread.sleep(500)
        compose.waitForIdle()
        assertEquals(emptyList<String>(), loaded.toList())

        compose.onNodeWithContentDescription("far").performScrollTo()
        compose.waitUntil(WAIT_MS) { loaded == listOf("far") }
    }

    @Test
    fun aPhotoThatCannotLoadSaysSo() {
        show(
            NoteDraft("Gone", "![lost](attachment:lost)\n\n![](attachment:unknown)", attachments = listOf(attachment("lost", thumbnail = false))),
            load = { error("offline") },
        )
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText("lost")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Photo unavailable").assertIsDisplayed()
    }

    @Test
    fun aPhotoIsResizedAndRemovedFromItsMenu() {
        show(NoteDraft("Trip", "Before\n\n![beach](attachment:a)\n\nAfter", attachments = listOf(attachment("a"))))

        compose.onNodeWithContentDescription("Photo options").performClick()
        compose.onNodeWithText("Small").performClick()
        assertEquals(160u, draft.attachments.single().displayWidth)
        compose.onNodeWithContentDescription("beach").assertWidthIsEqualTo(160.dp)

        compose.onNodeWithContentDescription("Photo options").performClick()
        compose.onNodeWithText("Remove photo").performClick()
        assertEquals("Before\n\n\nAfter", draft.body)
        compose.onNodeWithContentDescription("beach").assertDoesNotExist()
    }

    @Test
    fun whatIsTypedDuringAnUploadIsKeptAndTypingGoesOnBelowThePhoto() {
        show(NoteDraft("Trip", "Before"))
        val file = File.createTempFile("photo", ".jpg", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        file.writeBytes(picture)
        val target = PhotoTarget(NOTE, segment = 0, cursor = 6, blank = false, notebookId = DEFAULT_NOTEBOOK_ID, parentId = null)
        compose.runOnIdle {
            held.value = HeldPick(PickSlot.NOTE_PHOTO, "notes", "account", ArrayList(target.toList()), arrayListOf(Uri.fromFile(file).toString()))
        }
        compose.waitUntil(WAIT_MS) { finishUpload != null }

        val body = compose.onNode(hasSetTextAction() and hasText("Before"))
        body.performClick()
        body.performTextInputSelection(TextRange(6))
        body.performTextInput(" and during")
        compose.runOnIdle {
            draft = draft.copy(attachments = listOf(attachment("a")))
            finishUpload!!("a", "beach")
        }
        compose.waitForIdle()
        assertEquals("Before and during\n\n![beach](attachment:a)", draft.body)

        compose.onNode(isFocused()).performTextInput("After")
        assertEquals("Before and during\n\n![beach](attachment:a)\n\nAfter", draft.body)
        assertTrue(file.delete())
    }

    private companion object {
        const val NOTE = "note"
        const val WAIT_MS = 5_000L
    }
}
