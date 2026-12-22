package com.sealbook.app

import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.view.WindowManager.LayoutParams
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.window.DialogProperties
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.sealbook.app.data.SecretClipboard
import com.sealbook.app.data.storage.ScreenshotStore
import com.sealbook.app.ui.components.BlockScreenshots
import com.sealbook.app.ui.components.GuardScreenshots
import com.sealbook.app.ui.components.SecretDialogProperties
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What can be captured of the app's windows, and what copying the recovery words leaves behind. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class ScreenshotInstrumentedTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun launch() {
        allow(false)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun clean() {
        allow(false)
        scenario.close()
    }

    private fun allow(allowed: Boolean) = ScreenshotStore.save(allowed)

    private fun show(content: @Composable () -> Unit) = scenario.onActivity {
        it.setContent {
            GuardScreenshots(it.window)
            content()
        }
    }

    /** For each window of the app, the activity's first, whether it is kept from being captured. */
    private fun secureWindows(): List<Boolean> {
        compose.waitForIdle()
        lateinit var secure: List<Boolean>
        scenario.onActivity {
            secure = WindowInspector.getGlobalWindowViews().filter(View::isAttachedToWindow)
                .map { view -> (view.layoutParams as LayoutParams).flags and LayoutParams.FLAG_SECURE != 0 }
        }
        return secure
    }

    @Composable
    private fun Dialog(properties: DialogProperties) =
        AlertDialog(onDismissRequest = {}, confirmButton = {}, text = { Text("dialog") }, properties = properties)

    @Test
    fun nothingCanBeCapturedUnlessAllowed() {
        show { Dialog(DialogProperties()) }
        assertEquals(listOf(true, true), secureWindows())
    }

    @Test
    fun theSettingAppliesAtOnce() {
        show { Text("vault") }
        allow(true)
        assertEquals(listOf(false), secureWindows())
        allow(false)
        assertEquals(listOf(true), secureWindows())
    }

    @Test
    fun aSecretPageIsBlockedEvenWhenAllowed() {
        allow(true)
        val secret = mutableStateOf(true)
        show { if (secret.value) BlockScreenshots() }
        assertEquals(listOf(true), secureWindows())
        secret.value = false
        assertEquals(listOf(false), secureWindows())
    }

    @Test
    fun aSecretDialogIsBlockedEvenWhenAllowed() {
        allow(true)
        show { Dialog(SecretDialogProperties) }
        assertEquals(listOf(false, true), secureWindows())
    }

    @Test
    fun copiedWordsAreClearedButNothingCopiedSince() {
        compose.waitUntil { focused() }
        scenario.onActivity { activity ->
            val clipboard = activity.getSystemService(ClipboardManager::class.java)
            SecretClipboard.copy(activity, "one two three")
            assertEquals("one two three", clipboard.primaryClip?.getItemAt(0)?.text)
            SecretClipboard.clearIfHeld(activity)
            assertEquals(false, clipboard.hasPrimaryClip())

            SecretClipboard.copy(activity, "one two three")
            clipboard.setPrimaryClip(ClipData.newPlainText("Other", "something else"))
            SecretClipboard.clear(activity)
            assertEquals("something else", clipboard.primaryClip?.getItemAt(0)?.text)
        }
    }

    private fun focused(): Boolean {
        var focused = false
        scenario.onActivity { focused = it.hasWindowFocus() }
        return focused
    }
}
