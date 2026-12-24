package com.sealbook.app

import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.app.UiAutomation
import android.os.Bundle
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.data.api.SealbookHttp
import com.sealbook.app.data.storage.DeviceStorage
import com.sealbook.app.viewmodel.AuthViewModel
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * Walks a new account past its recovery words, and tries to get back to them.
 *
 * Reads the screen as an accessibility service does and turns the device, so
 * that the app runs on its own frame clock. Takes the runner arguments
 * [SignOutDuringSignInTest] does, and is skipped without them.
 */
@RunWith(AndroidJUnit4::class)
class RecoveryWordsShownOnceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val arguments = InstrumentationRegistry.getArguments()
    private val server = arguments.getString("sealbookServer")
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun register() {
        assumeTrue("no sealbookServer", server != null)
        DeviceStorage(app).saveServer(server!!)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        arguments.getString("sealbookCa")?.let {
            SealbookHttp.trust(CustomCa.parse(Base64.decode(it, Base64.DEFAULT)))
        }
        scenario.onActivity {
            auth(it).register("once" + UUID.randomUUID().toString().take(8), PASSWORD)
        }
        await(PHRASE_PAGE)
    }

    @After
    fun clean() {
        instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        if (!::scenario.isInitialized) return
        scenario.onActivity { auth(it).signOut() }
        scenario.close()
        SealbookHttp.trust(null)
    }

    private fun auth(activity: MainActivity) = ViewModelProvider(activity)[AuthViewModel::class.java]

    // Compose does not answer findAccessibilityNodeInfosByText.
    private fun find(text: String): AccessibilityNodeInfo? = find { it.text?.toString() == text }

    private fun find(matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        instrumentation.uiAutomation.rootInActiveWindow?.let { find(it, matches) }

    private fun find(node: AccessibilityNodeInfo, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        if (matches(node)) {
            node
        } else {
            (0 until node.childCount).firstNotNullOfOrNull { i -> node.getChild(i)?.let { find(it, matches) } }
        }

    private fun await(text: String): AccessibilityNodeInfo = awaitNode(text) { it.text?.toString() == text }

    private fun awaitNode(what: String, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            find(matches)?.let { return it }
            Thread.sleep(50)
        }
        throw AssertionError("not shown: $what")
    }

    private fun click(text: String) {
        val clickable = generateSequence(await(text)) { it.parent }.first { it.isClickable }
        assertTrue("could not click: $text", clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    /** Long enough for a page to be navigated to and to slide in. */
    private fun assertWordsStayAway(whenever: String) {
        val until = System.currentTimeMillis() + SETTLE_MS
        while (System.currentTimeMillis() < until) {
            assertFalse("the words were shown $whenever", find(PHRASE_PAGE) != null)
            Thread.sleep(50)
        }
    }

    private fun rotate(rotation: Int) {
        lateinit var before: MainActivity
        scenario.onActivity { before = it }
        assertTrue(instrumentation.uiAutomation.setRotation(rotation))
        val deadline = System.currentTimeMillis() + WAIT_MS
        var recreated = false
        while (!recreated) {
            assertTrue("the rotation did not recreate the activity", System.currentTimeMillis() < deadline)
            Thread.sleep(50)
            scenario.onActivity { recreated = it !== before }
        }
    }

    private fun continuePast() {
        click(PHRASE_PAGE)
        instrumentation.waitForIdleSync()
        Thread.sleep(CLICK_MS)
        click("Continue")
        await(WELCOME_PAGE)
    }

    @Test
    fun rotatingShowsTheWordsOnlyUntilTheyAreContinuedPast() {
        rotate(UiAutomation.ROTATION_FREEZE_90)
        await(PHRASE_PAGE)

        continuePast()
        rotate(UiAutomation.ROTATION_FREEZE_0)

        assertWordsStayAway("after a rotation")
    }

    @Test
    fun goingBackDoesNotReturnToTheWords() {
        continuePast()

        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)

        assertWordsStayAway("after going back")
        assertTrue("still on the welcome page", find(WELCOME_PAGE) == null)
    }

    @Test
    fun aNameGivenOnTheWelcomePageIsUsedToGreet() {
        continuePast()

        val field = awaitNode("the name field") { it.isEditable }
        val typed = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Ada")
        }
        assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, typed))
        await("Ada")
        click("Start using Sealbook")

        awaitNode("a greeting with the name") {
            it.text?.matches(Regex("Good (morning|afternoon|evening), Ada")) == true
        }
    }

    @Test
    fun theUnlockScreenShowsTheNameOnlyOnceAskedTo() {
        aNameGivenOnTheWelcomePageIsUsedToGreet()

        scenario.onActivity { auth(it).lock() }
        await("Welcome back")

        scenario.onActivity { auth(it).login(PASSWORD) }
        awaitNode("Home") { it.text?.startsWith("Good ") == true }
        scenario.onActivity { auth(it).setShowNameWhenLocked(true) }
        scenario.onActivity { auth(it).lock() }
        await("Welcome back, Ada")

        scenario.recreate()
        await("Welcome back, Ada")
    }

    private companion object {
        const val PASSWORD = "correct horse battery staple"
        const val WAIT_MS = 15_000L
        const val SETTLE_MS = 2_500L
        const val CLICK_MS = 300L
        const val PHRASE_PAGE = "I have stored these words safely"
        const val WELCOME_PAGE = "Welcome to Sealbook"
    }
}
