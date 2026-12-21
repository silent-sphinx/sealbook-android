package com.sealbook.app.data.drive

import com.sealbook.app.data.api.NotOnDeviceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Collections

/**
 * Fetches thumbnails a few at a time, and remembers those that could not be read,
 * so that one is not fetched again each time it scrolls into view.
 */
class ThumbFetches {
    private val permits = Semaphore(AT_ONCE)
    private val failed: MutableSet<String> = Collections.synchronizedSet(HashSet())

    private val _round = MutableStateFlow(0)
    /** Moves on when what could not be fetched is worth asking for again. */
    val round: StateFlow<Int> = _round.asStateFlow()

    /** What [fetch] gives for [id], or null when it cannot be had. */
    suspend fun <T : Any> get(id: String, fetch: suspend () -> T?): T? {
        if (id in failed) return null
        return permits.withPermit {
            try {
                fetch() ?: null.also { failed += id }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: NotOnDeviceException) {
                // Nothing is wrong with it, so it is asked for again when it next comes into view.
                null
            } catch (_: Throwable) {
                failed += id
                null
            }
        }
    }

    fun backOnline() {
        failed.clear()
        _round.value++
    }

    private companion object {
        const val AT_ONCE = 4
    }
}
