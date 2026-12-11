package com.sealbook.app

import com.sealbook.app.data.UnlockRules
import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.CertificateChange
import com.sealbook.app.data.api.CertificateChangedException
import com.sealbook.app.data.api.transportError
import com.sealbook.app.data.model.DeviceState
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_android.passwordCheckMatches
import uniffi.sealbook_android.passwordCheckSeal

class UnlockRulesTest {

    private fun device(account: String = "acct", id: String = "dev") = DeviceState(
        server = "https://example.test",
        username = "user",
        accountId = account,
        collectionId = "col",
        deviceId = id,
        hpkeSk = "",
        mldsaSeed = "",
        ed25519Sk = "",
    )

    @Test
    fun the_check_context_names_the_account_and_device() {
        assertEquals(UnlockRules.checkContext(device()), UnlockRules.checkContext(device()))
        assertNotEquals(UnlockRules.checkContext(device()), UnlockRules.checkContext(device(account = "other")))
        assertNotEquals(UnlockRules.checkContext(device()), UnlockRules.checkContext(device(id = "other")))
    }

    @Test
    fun a_sealed_check_matches_only_its_password_and_device() {
        val context = UnlockRules.checkContext(device())
        val record = passwordCheckSeal("correct horse", context)
        assertTrue(passwordCheckMatches(record, "correct horse", context))
        assertFalse(passwordCheckMatches(record, "wrong horse", context))
        assertFalse(passwordCheckMatches(record, "correct horse", UnlockRules.checkContext(device(id = "other"))))
    }

    @Test
    fun no_answer_from_the_server_is_unreachable() {
        assertTrue(UnlockRules.unreachable(IOException("connection refused")))
        assertTrue(UnlockRules.unreachable(ApiError("timeout", 0)))
    }

    @Test
    fun a_certificate_or_a_status_is_an_answer() {
        val change = CertificateChange("https://example.test", "AA", CertificateChange.Kind.PINNED_CHANGED)
        assertFalse(UnlockRules.unreachable(CertificateChangedException(change)))
        assertFalse(UnlockRules.unreachable(transportError(IOException("invalid peer certificate"))))
        assertFalse(UnlockRules.unreachable(ApiError("wrong password", 401)))
    }

    @Test
    fun a_busy_or_unreachable_server_is_tried_again() {
        assertTrue(UnlockRules.retryLater(IOException("connection refused")))
        assertTrue(UnlockRules.retryLater(ApiError("unavailable", 503)))
        assertTrue(UnlockRules.retryLater(ApiError("slow down", 429)))
    }

    @Test
    fun the_sign_in_retry_backs_off_to_five_minutes() {
        assertEquals(15_000L, UnlockRules.reconnectDelayMs(0))
        assertEquals(30_000L, UnlockRules.reconnectDelayMs(1))
        assertEquals(60_000L, UnlockRules.reconnectDelayMs(2))
        assertEquals(120_000L, UnlockRules.reconnectDelayMs(3))
        assertEquals(300_000L, UnlockRules.reconnectDelayMs(5))
        assertEquals(300_000L, UnlockRules.reconnectDelayMs(1_000))
    }

    @Test
    fun a_refusal_is_not_tried_again() {
        assertFalse(UnlockRules.retryLater(ApiError("wrong password", 401)))
        assertFalse(UnlockRules.retryLater(ApiError("revoked", 403)))
        assertFalse(UnlockRules.retryLater(transportError(IOException("invalid peer certificate"))))
        assertFalse(UnlockRules.retryLater(IllegalStateException("roster check failed")))
    }
}
