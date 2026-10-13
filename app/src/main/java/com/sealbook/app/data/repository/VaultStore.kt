package com.sealbook.app.data.repository

import com.sealbook.app.data.model.Session

/**
 * The one [VaultRepository] per signed-in session, shared across screens.
 *
 * A view model is recreated whenever its screen leaves and returns, so the
 * repository cannot live on one: it is held here, keyed by the session, and the
 * three screens' view models all reach the same instance. [release] drops it on
 * lock or sign-out so the next session starts with a clean read.
 */
object VaultStore {

    private val repositories = HashMap<String, VaultRepository>()

    @Synchronized
    fun of(session: Session): VaultRepository {
        val key = keyOf(session)
        val existing = repositories[key]
        // A re-login builds a new session under the same key; the old repository
        // holds a stale token, so it is replaced rather than reused.
        if (existing != null && existing.session === session) return existing
        existing?.close()
        return VaultRepository(session).also { repositories[key] = it }
    }

    @Synchronized
    fun release(session: Session) {
        repositories.remove(keyOf(session))?.close()
    }

    private fun keyOf(session: Session): String =
        "${session.state.collectionId}/${session.state.deviceId}"
}
