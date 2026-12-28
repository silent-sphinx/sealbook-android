package com.sealbook.app

import android.app.Application
import android.content.ClipboardManager
import android.text.InputType
import android.util.Base64
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.data.api.SealbookHttp
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.storage.DeviceStorage
import com.sealbook.app.ui.auth.RecoverScreen
import com.sealbook.app.ui.components.PhraseConfirmDialog
import com.sealbook.app.ui.settings.SettingsPage
import com.sealbook.app.ui.settings.SettingsScreen
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.viewmodel.AuthUiState
import com.sealbook.app.viewmodel.AuthViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * The recovery words and the account password, as the screen, the clipboard and
 * the keyboard see them.
 *
 * The tests that need an account are skipped without the runner arguments
 * [SignOutDuringSignInTest] takes.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class SecretEntryInstrumentedTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val arguments = InstrumentationRegistry.getArguments()
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun launch() {
        arguments.getString("sealbookServer")?.let { DeviceStorage(app).saveServer(it) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun clean() {
        scenario.onActivity { auth(it).signOut() }
        scenario.close()
        SealbookHttp.trust(null)
    }

    private fun auth(activity: MainActivity) = ViewModelProvider(activity)[AuthViewModel::class.java]

    private fun state(): AuthUiState {
        lateinit var state: AuthUiState
        scenario.onActivity { state = auth(it).uiState.value }
        return state
    }

    private fun register(): Session {
        assumeTrue("no sealbookServer", arguments.getString("sealbookServer") != null)
        arguments.getString("sealbookCa")?.let {
            SealbookHttp.trust(CustomCa.parse(Base64.decode(it, Base64.DEFAULT)))
        }
        scenario.onActivity {
            auth(it).register("phr" + UUID.randomUUID().toString().take(8), "correct horse battery staple")
        }
        compose.waitUntil(WAIT_MS) { state().run { currentSession != null || errorMessage != null } }
        return checkNotNull(state().currentSession) { "registration failed: ${state().errorMessage}" }
    }

    private fun awaitText(text: String) = compose.waitUntil(WAIT_MS) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun assertWordsNotShown(whenever: String) {
        compose.waitForIdle()
        assertEquals(whenever, 0, compose.onAllNodesWithText(PHRASE_PAGE).fetchSemanticsNodes().size)
    }

    private fun show(content: @Composable () -> Unit) =
        scenario.onActivity { it.setContent { SealbookTheme(content = content) } }

    /** Focuses a field, and asks its window what it tells the keyboard. */
    private fun assertKeyboardSeesAPassword(field: SemanticsMatcher) {
        compose.onNode(field).performClick()
        compose.waitForIdle()
        val info = EditorInfo()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val focused = WindowInspector.getGlobalWindowViews().last(View::hasWindowFocus).findFocus()
            assertNotNull("no input connection", focused?.onCreateInputConnection(info))
        }
        assertEquals(
            "variation of ${field.description}",
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            info.inputType and InputType.TYPE_MASK_VARIATION,
        )
        assertEquals(
            "autocorrect of ${field.description}",
            0,
            info.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT,
        )
    }

    private fun field(text: String) = hasSetTextAction() and hasText(text)

    @Test
    fun aLockForgetsTheWords() {
        register()
        awaitText(PHRASE_PAGE)

        scenario.onActivity { auth(it).lock() }
        awaitText("Unlock")

        assertTrue("still held", state().recoveryPhrase == null)
        assertWordsNotShown("after a lock")
    }

    @Test
    fun theWordsAreCopiedAsASecret() {
        register()
        awaitText(PHRASE_PAGE)
        compose.onNodeWithText("Copy words").performClick()
        compose.waitForIdle()

        scenario.onActivity {
            val description = it.getSystemService(ClipboardManager::class.java).primaryClipDescription
            assertNotNull("nothing copied", description)
            assertTrue("not marked sensitive", description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true)
        }
    }

    @Test
    fun theWordsCannotBeCaptured() {
        register()
        awaitText(PHRASE_PAGE)
        scenario.onActivity {
            assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
    }

    @Test
    fun recoveryWordsAreTypedAsAPassword() {
        show { RecoverScreen(isLoading = false, errorMessage = null, onRecover = { _, _, _ -> }, onBack = {}) }
        assertKeyboardSeesAPassword(field("word1 word2 word3 ..."))
    }

    @Test
    fun wordsTypedBackAreTypedAsAPassword() {
        val words = (1..24).joinToString(" ") { "word$it" }
        show { PhraseConfirmDialog(phrase = words, onConfirmed = {}, onAbandon = {}) }
        compose.onNodeWithText("I have written them down").performClick()
        compose.waitForIdle()
        val labels = (1..24).map { "Word $it" }
            .filter { compose.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(3, labels.size)
        labels.forEach { assertKeyboardSeesAPassword(field(it)) }
    }

    @Test
    fun settingsAskForThePasswordAsAPassword() {
        val session = register()
        fun open(page: SettingsPage) {
            show { SettingsScreen(session = session, page = page, onBack = {}, onLock = {}) }
            compose.waitForIdle()
        }

        fun assertNotAskedYet() =
            assertEquals(0, compose.onAllNodes(field("Current password")).fetchSemanticsNodes().size)

        open(SettingsPage.PASSWORD)
        listOf("New password", "Confirm new password").forEach {
            assertKeyboardSeesAPassword(field(it))
            compose.onNode(field(it)).performTextInput("another horse battery staple")
        }
        assertNotAskedYet()
        compose.onNodeWithText("Change password...").performScrollTo().performClick()
        assertKeyboardSeesAPassword(field("Current password"))
        compose.onNodeWithText("Cancel").performClick()

        open(SettingsPage.PROFILE)
        compose.onNode(field("New username")).performScrollTo().performTextInput("someone-else")
        assertNotAskedYet()
        compose.onNodeWithText("Change username...").performScrollTo().performClick()
        assertKeyboardSeesAPassword(field("Current password"))
        compose.onNodeWithText("Cancel").performClick()

        open(SettingsPage.RECOVERY)
        compose.onNodeWithText("Generate new phrase...").performScrollTo().performClick()
        assertKeyboardSeesAPassword(field("Current password"))

        open(SettingsPage.LEAVE)
        compose.onNodeWithText("Delete account...").performScrollTo().performClick()
        compose.onNodeWithText("Delete account?").assertIsDisplayed()
        assertKeyboardSeesAPassword(field("Current password"))
    }

    @Test
    fun aWrongPasswordKeepsThePromptUp() {
        val session = register()
        show { SettingsScreen(session = session, page = SettingsPage.PROFILE, onBack = {}, onLock = {}) }
        compose.waitForIdle()

        compose.onNode(field("New username")).performScrollTo().performTextInput(session.state.username)
        compose.onNodeWithText("Change username...").performScrollTo().performClick()
        awaitText("That is already the account name.")
        assertEquals(0, compose.onAllNodesWithText("Change username?").fetchSemanticsNodes().size)

        compose.onNode(hasSetTextAction() and hasText(session.state.username)).performTextInput("two")
        compose.onNodeWithText("Change username...").performScrollTo().performClick()
        compose.onNode(field("Current password")).performTextInput("not the password")
        compose.onNodeWithText("Change username").performClick()
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithText("Changing...").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Change username?").assertIsDisplayed()

        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Change username?").fetchSemanticsNodes().size)
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val PHRASE_PAGE = "I have stored these words safely"
    }
}
