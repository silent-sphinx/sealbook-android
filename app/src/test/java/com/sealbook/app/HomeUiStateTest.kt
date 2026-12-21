package com.sealbook.app

import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.ui.home.Overview
import com.sealbook.app.viewmodel.homeUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeUiStateTest {

    @Test
    fun `before the vault copy is read there is no overview to build`(): Unit = runBlocking {
        var built = false
        val state = homeUiState(VaultState(loaded = false)) { built = true; Overview() }

        assertNull(state.overview)
        assertFalse("mapping an unread vault publishes the default settings", built)
        assertTrue(state.loading)
    }

    @Test
    fun `the vault copy is shown while the server is still being read`(): Unit = runBlocking {
        val overview = Overview(greeting = "Good evening")
        val state = homeUiState(VaultState(loaded = true, isLoading = true, connecting = true)) { overview }

        assertEquals(overview, state.overview)
        assertTrue(state.loading)
    }

    @Test
    fun `a finished read is not loading`(): Unit = runBlocking {
        val state = homeUiState(VaultState(loaded = true, isLoading = false)) { Overview() }

        assertFalse(state.loading)
    }
}
