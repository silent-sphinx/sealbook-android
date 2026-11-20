package com.sealbook.app.data

import uniffi.sealbook_core.PasswordStrength
import uniffi.sealbook_core.passwordStrength

/**
 * Why a new password is refused, checked before anything is sent.
 *
 * Under OPAQUE the server never sees the password, so it cannot make this check
 * and a modified client could skip it. The rule is core's, so every client
 * refuses and explains the same way.
 */
object PasswordPolicy {
    /** The sentence to show for a refusal, or null when the password is acceptable. */
    fun problem(
        password: String,
        username: String,
        strength: (String, String) -> PasswordStrength = ::passwordStrength,
    ): String? {
        val result = strength(password, username)
        if (result.acceptable) return null
        return (listOf("That password is too easy to guess.") + listOfNotNull(result.warning) + result.suggestions)
            .joinToString(" ")
    }
}
