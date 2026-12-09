package com.sealbook.app

import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.model.FeatureKey.BOOKMARKS
import com.sealbook.app.data.model.FeatureKey.CALENDAR
import com.sealbook.app.data.model.FeatureKey.CONTACTS
import com.sealbook.app.data.model.FeatureKey.DRIVE
import com.sealbook.app.data.model.FeatureKey.NOTES
import com.sealbook.app.data.model.FeatureKey.TASKS
import com.sealbook.app.data.storage.PinnedTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinnedTabsTest {
    private val all = FeatureKey.entries

    @Test
    fun nothingSavedPinsTheFirstThreeSwitchedOn() {
        assertEquals(listOf(CONTACTS, CALENDAR, NOTES), PinnedTabs.resolve(null, all))
        assertEquals(listOf(CALENDAR, BOOKMARKS, TASKS), PinnedTabs.resolve(null, listOf(TASKS, BOOKMARKS, CALENDAR)))
    }

    @Test
    fun savedPicksKeepSectionOrderAndDropWhatIsOff() {
        assertEquals(listOf(CALENDAR, TASKS, DRIVE), PinnedTabs.resolve(listOf(DRIVE, TASKS, CALENDAR), all))
        assertEquals(listOf(TASKS), PinnedTabs.resolve(listOf(DRIVE, TASKS), all - DRIVE))
        assertEquals(emptyList<FeatureKey>(), PinnedTabs.resolve(emptyList(), all))
    }

    @Test
    fun neverMoreThanThree() {
        assertEquals(3, PinnedTabs.resolve(all, all).size)
    }

    @Test
    fun encodingRoundTripsAndSkipsUnknownKeys() {
        val picks = listOf(NOTES, DRIVE)
        assertEquals(picks, PinnedTabs.decode(PinnedTabs.encode(picks)))
        assertEquals(listOf(TASKS), PinnedTabs.decode("messages,tasks"))
        assertEquals(emptyList<FeatureKey>(), PinnedTabs.decode(""))
        assertNull(PinnedTabs.decode(null))
    }
}
