package com.sealbook.app

import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.ui.shell.SyncTone
import com.sealbook.app.ui.shell.syncSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncSummaryTest {
    private val loaded = VaultState(isLoading = false, loaded = true)

    @Test
    fun aQuietVaultIsSynced() {
        assertEquals(SyncTone.Synced, syncSummary(loaded).tone)
        assertEquals("Synced", syncSummary(loaded).label)
    }

    @Test
    fun queuedWritesWait() {
        val summary = syncSummary(loaded.copy(pending = 2))
        assertEquals(SyncTone.Waiting, summary.tone)
        assertEquals("2 waiting to sync", summary.label)
    }

    @Test
    fun offlineWaitsAndStillCountsTheQueue() {
        val summary = syncSummary(loaded.copy(offline = true, pending = 1))
        assertEquals(SyncTone.Waiting, summary.tone)
        assertEquals("Offline, 1 waiting to sync", summary.label)
    }

    @Test
    fun aSignInBehindTheVaultCopyIsSyncingNotOffline() {
        val summary = syncSummary(loaded.copy(offline = true, connecting = true))
        assertEquals(SyncTone.Busy, summary.tone)
        assertEquals("Syncing", summary.label)
    }

    @Test
    fun anUnreachableServerWaitsAndIsNotSynced() {
        val summary = syncSummary(loaded.copy(unreachable = true, pending = 1))
        assertEquals(SyncTone.Waiting, summary.tone)
        assertEquals("Couldn't reach the server, 1 waiting to sync", summary.label)
    }

    @Test
    fun loadingIsBusyAndAFailedLoadIsAProblem() {
        assertEquals(SyncTone.Busy, syncSummary(VaultState()).tone)
        assertEquals(SyncTone.Problem, syncSummary(loaded.copy(error = RuntimeException())).tone)
        assertEquals(SyncTone.Waiting, syncSummary(loaded.copy(signInNeeded = true)).tone)
    }
}
