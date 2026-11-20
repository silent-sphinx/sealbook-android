package com.sealbook.app.data

import java.security.SecureRandom
import kotlinx.coroutines.CompletableDeferred

/**
 * The check that stands between a new recovery phrase and the rotation that
 * installs it.
 *
 * A rotation replaces every phrase, and one shown only after the server has
 * committed is lost if the app dies on that screen, leaving a wrap for a phrase
 * nobody holds. So the phrase is shown first and the user re-enters a few of its
 * words, chosen at random so a glance and a tap cannot pass it.
 */
object PhraseCheck {
    /** How many words the user types back. */
    const val WORD_COUNT = 3

    private val secureRandom = SecureRandom()

    /** Distinct 0-based positions, ascending. [nextInt] is injectable for a fixed draw. */
    fun positions(
        wordCount: Int,
        count: Int = WORD_COUNT,
        nextInt: (Int) -> Int = secureRandom::nextInt,
    ): List<Int> {
        val wanted = minOf(count, wordCount)
        val chosen = sortedSetOf<Int>()
        while (chosen.size < wanted) chosen.add(nextInt(wordCount))
        return chosen.toList()
    }

    /** Whether [typed] holds, in order, exactly the words at [positions]. */
    fun matches(words: List<String>, positions: List<Int>, typed: List<String>): Boolean =
        typed.size == positions.size &&
            positions.indices.all { typed[it].trim().lowercase() == words[positions[it]] }
}

/** Thrown into a rotation when the user closes the phrase check without passing it. */
class RotationAbandoned : Exception("The key change was cancelled before anything was sent.")

/**
 * Holds a rotation between "everything is signed" and "send it" until the user has
 * passed the phrase check, or gives up on it.
 */
class PhraseGate {
    private var waiting: CompletableDeferred<Unit>? = null

    /** Suspends until [confirmed]; throws [RotationAbandoned] if [abandoned] comes first. */
    suspend fun await(show: (String?) -> Unit, phrase: String) {
        val gate = CompletableDeferred<Unit>()
        waiting = gate
        show(phrase)
        try {
            gate.await()
        } finally {
            waiting = null
            show(null)
        }
    }

    fun confirmed() {
        waiting?.complete(Unit)
    }

    fun abandoned() {
        waiting?.completeExceptionally(RotationAbandoned())
    }
}
