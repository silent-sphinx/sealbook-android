package com.sealbook.app

import com.sealbook.app.data.SessionKeeper
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** What becomes of a session once the app that opened it is closed. */
class SessionKeeperTest {

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val busy = MutableStateFlow(true)
    private val closed = mutableListOf<String>()
    private val started = System.nanoTime()
    private var slept = 0L

    private fun now() = (System.nanoTime() - started) / 1_000_000 + slept
    private val keeper = SessionKeeper(scope, ::now, busy) { closed += it.token }

    private fun session(name: String) = Session(
        state = DeviceState(
            server = "", username = "", accountId = "a", collectionId = "c", deviceId = "d",
            hpkeSk = "", mldsaSeed = "", ed25519Sk = "",
        ),
        collectionKey = "", token = name,
    )

    @After
    fun stop() = scope.cancel()

    @Test
    fun withNothingTransferringItClosesAtOnce() {
        busy.value = false
        keeper.keep(session("a"), lockAt = null)
        assertEquals(listOf("a"), closed)
    }

    @Test
    fun itStaysOpenUntilTheLastTransferEnds() {
        keeper.keep(session("a"), lockAt = null)
        assertEquals(emptyList<String>(), closed)
        busy.value = false
        assertEquals(listOf("a"), closed)
        keeper.end()
        assertEquals(listOf("a"), closed)
    }

    @Test
    fun theIdleLockClosesItWithATransferStillRunning() = runBlocking {
        keeper.keep(session("a"), lockAt = now() + 100)
        assertEquals(emptyList<String>(), closed)
        delay(1_000)
        assertEquals(listOf("a"), closed)
    }

    @Test
    fun aLockThatFellDueWhileTheDeviceSleptIsNotMissed() {
        slept = 60_000
        keeper.keep(session("a"), lockAt = 1)
        assertEquals(listOf("a"), closed)
    }

    @Test
    fun anUnlockEndsItAndItsTransfersEndingLaterCloseNothingElse() {
        keeper.keep(session("a"), lockAt = null)
        keeper.end()
        assertEquals(listOf("a"), closed)
        keeper.keep(session("b"), lockAt = null)
        keeper.keep(session("c"), lockAt = null)
        assertEquals(listOf("a", "b"), closed)
        busy.value = false
        assertEquals(listOf("a", "b", "c"), closed)
    }
}
