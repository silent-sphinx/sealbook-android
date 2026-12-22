package com.sealbook.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.calendar.ReminderEntry
import com.sealbook.app.reminders.ReminderScheduler
import com.sealbook.app.reminders.ReminderStore
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderSignOutInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext.applicationContext
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @Before
    fun allowNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun clean() {
        ReminderScheduler.clear(app)
        KEYS.forEach { notifications.cancel(it, 0) }
    }

    private fun shown() = notifications.activeNotifications.mapNotNull { it.tag }.filter { it in KEYS }.toSet()

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!done()) {
            assertTrue("timed out waiting: $what", System.currentTimeMillis() < deadline)
            Thread.sleep(50)
        }
    }

    private fun due(key: String, contactId: String?) = System.currentTimeMillis().let { now ->
        ReminderEntry(
            key = key,
            eventId = key,
            fireAt = now,
            title = "Private title",
            allDay = false,
            startAt = now,
            endAt = null,
            location = null,
            contactId = contactId,
        )
    }

    @Test
    fun signingOutTakesDownTheRemindersAlreadyShowing() {
        ReminderStore(app).save(listOf(due(EVENT, contactId = null), due(DATE, contactId = "contact")))
        ReminderScheduler.deliverDue(app)
        await("both reminders to show") { shown() == KEYS }

        ReminderScheduler.clear(app)

        await("the reminders to be taken down") { shown().isEmpty() }
    }

    private companion object {
        const val EVENT = "reminder-test-event"
        const val DATE = "reminder-test-date"
        val KEYS = setOf(EVENT, DATE)
    }
}
