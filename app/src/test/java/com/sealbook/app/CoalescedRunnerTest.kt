package com.sealbook.app

import com.sealbook.app.data.repository.CoalescedRunner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoalescedRunnerTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = Channel<Int>(Channel.UNLIMITED)

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `a request made during a run gets a run of its own afterwards`(): Unit = runBlocking {
        val release = CompletableDeferred<Unit>()
        var runs = 0
        val runner = CoalescedRunner(scope) {
            runs++
            started.send(runs)
            if (runs == 1) release.await()
        }

        runner.request()
        assertEquals(1, withTimeout(5_000) { started.receive() })
        // As a reconnect does while the vault copy is still being listed.
        runner.request()
        release.complete(Unit)

        assertEquals(2, withTimeout(5_000) { started.receive() })
    }

    @Test
    fun `requests made during one run collapse into one more run`(): Unit = runBlocking {
        val release = CompletableDeferred<Unit>()
        var runs = 0
        val runner = CoalescedRunner(scope) {
            runs++
            started.send(runs)
            if (runs == 1) release.await()
        }

        runner.request()
        withTimeout(5_000) { started.receive() }
        repeat(3) { runner.request() }
        release.complete(Unit)

        assertEquals(2, withTimeout(5_000) { started.receive() })
        assertNull(withTimeoutOrNull(300) { started.receive() })
    }

    @Test
    fun `a request after a run has finished starts a new one`(): Unit = runBlocking {
        var runs = 0
        val runner = CoalescedRunner(scope) {
            runs++
            started.send(runs)
        }

        runner.request()
        withTimeout(5_000) { started.receive() }
        runner.request()

        assertEquals(2, withTimeout(5_000) { started.receive() })
    }
}
