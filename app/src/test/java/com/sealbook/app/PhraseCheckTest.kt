package com.sealbook.app

import com.sealbook.app.data.PhraseCheck
import com.sealbook.app.data.PhraseGate
import com.sealbook.app.data.RotationAbandoned
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PhraseCheckTest {
    private val words = List(24) { "word${it + 1}" }

    @Test
    fun `positions are distinct, ascending and inside the phrase`() {
        repeat(200) {
            val positions = PhraseCheck.positions(24)
            assertEquals(PhraseCheck.WORD_COUNT, positions.size)
            assertEquals(positions.sorted(), positions)
            assertEquals(positions.size, positions.toSet().size)
            assertTrue(positions.all { it in 0 until 24 })
        }
    }

    @Test
    fun `a fixed draw gives a fixed check`() {
        val draws = ArrayDeque(listOf(0, 12, 12, 23))
        assertEquals(listOf(0, 12, 23), PhraseCheck.positions(24) { draws.removeFirst() })
    }

    @Test
    fun `the right words match in any case and with stray spaces`() {
        val positions = listOf(2, 9, 20)
        assertTrue(PhraseCheck.matches(words, positions, listOf(" Word3", "word10 ", "WORD21")))
    }

    @Test
    fun `a wrong, swapped or missing word does not match`() {
        val positions = listOf(2, 9, 20)
        assertFalse(PhraseCheck.matches(words, positions, listOf("word3", "word10", "word22")))
        assertFalse(PhraseCheck.matches(words, positions, listOf("word10", "word3", "word21")))
        assertFalse(PhraseCheck.matches(words, positions, listOf("word3", "word10")))
    }

    @Test
    fun `the gate holds the rotation until the phrase is confirmed`() = runBlocking {
        val gate = PhraseGate()
        val shown = mutableListOf<String?>()
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { gate.await({ shown.add(it) }, "the phrase") }
        assertEquals(listOf<String?>("the phrase"), shown)
        assertTrue(waiting.isActive)
        gate.confirmed()
        waiting.await()
        assertEquals(listOf<String?>("the phrase", null), shown)
    }

    @Test
    fun `abandoning the gate throws into the rotation`() = runBlocking {
        val gate = PhraseGate()
        // Supervised, so the failure reaches the await below instead of cancelling
        // the test's own scope first.
        supervisorScope {
            val waiting = async(start = CoroutineStart.UNDISPATCHED) { gate.await({}, "the phrase") }
            gate.abandoned()
            try {
                waiting.await()
                fail("the rotation went ahead")
            } catch (_: RotationAbandoned) {
                // Nothing was sent, which the rotation test checks against the wire.
            }
        }
    }
}
