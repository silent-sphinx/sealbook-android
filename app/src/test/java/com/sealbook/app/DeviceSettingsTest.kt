package com.sealbook.app

import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.settings.recoveryWordsFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DeviceSettingsTest {

    @Test
    fun theWordsFileMatchesTheWebDownload() {
        val words = (1..12).map { "word$it" }
        val expected = listOf(
            "Sealbook Recovery Words",
            "========================",
            "",
        ) + words.mapIndexed { i, w -> "${(i + 1).toString().padStart(2, ' ')}. $w" } + listOf(
            "",
            "Raw phrase:",
            words.joinToString(" "),
            "",
            "Keep this file safe and secret.",
            "",
        )
        assertEquals(expected.joinToString("\n"), recoveryWordsFile(words))
        assertTrue(recoveryWordsFile(words).contains("\n 9. word9\n10. word10\n"))
    }

    @Test
    fun revokingThisDeviceIsRefusedBeforeSigningIn() {
        val state = DeviceState(
            server = "https://vault.invalid",
            username = "ada",
            accountId = "a",
            collectionId = "c",
            deviceId = "this-device",
            kdfSalt = "",
            hpkeSk = "",
            mldsaSeed = "",
            ed25519Sk = "",
        )
        val session = Session(state = state, collectionKey = "", token = "")
        val refused = runCatching {
            runBlocking { AuthClient().rotateVault(session, "this-device", "password") }
        }.exceptionOrNull()
        assertTrue(refused is IllegalArgumentException)
        assertEquals("You cannot revoke the device you are signed in on.", refused?.message)
    }
}
