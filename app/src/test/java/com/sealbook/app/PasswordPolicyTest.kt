package com.sealbook.app

import com.sealbook.app.data.PasswordPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.sealbook_core.PasswordStrength

class PasswordPolicyTest {
    private fun scored(acceptable: Boolean, warning: String? = null, suggestions: List<String> = emptyList()) =
        { _: String, _: String -> PasswordStrength(if (acceptable) 3u.toUByte() else 1u.toUByte(), acceptable, warning, suggestions) }

    @Test
    fun anAcceptablePasswordHasNoProblem() {
        assertNull(PasswordPolicy.problem("correct vivid harbour lantern", "alice", scored(true)))
    }

    @Test
    fun aRefusalCarriesCoresWarningAndSuggestions() {
        val problem = PasswordPolicy.problem(
            "password123",
            "alice",
            scored(false, "This is a very common password.", listOf("Add another word or two.")),
        )
        assertEquals(
            "That password is too easy to guess. This is a very common password. Add another word or two.",
            problem,
        )
    }

    @Test
    fun theUsernameIsPassedToTheCheck() {
        var seen = ""
        PasswordPolicy.problem("x", "alice") { _, username ->
            seen = username
            PasswordStrength(4u.toUByte(), true, null, emptyList())
        }
        assertEquals("alice", seen)
    }
}
