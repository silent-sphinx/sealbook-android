package com.sealbook.app

import com.sealbook.app.data.storage.AutoLockStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLockStoreTest {
    @Test
    fun theDefaultIsOneOfTheOptions() {
        assertTrue(AutoLockStore.DEFAULT_MINUTES in AutoLockStore.OPTIONS)
    }

    @Test
    fun labelsMatchTheWebClient() {
        assertEquals(
            listOf(
                "After 1 minute",
                "After 5 minutes",
                "After 15 minutes",
                "After 30 minutes",
                "After 1 hour",
                "After 4 hours",
                "Never",
            ),
            AutoLockStore.OPTIONS.map(AutoLockStore::label),
        )
    }
}
