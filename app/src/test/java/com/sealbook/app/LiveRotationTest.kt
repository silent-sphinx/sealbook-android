package com.sealbook.app

import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import uniffi.sealbook_android.HttpClient

/**
 * Rotations against a live server that only takes one from a recent login.
 * Skipped unless `scripts/e2e-hosts.sh` set the server. Apart from
 * [LiveServerTest], which uses up most of the sign-ins a server allows one
 * address in a minute.
 */
class LiveRotationTest {

    private val server: String? = System.getenv("SEALBOOK_E2E_SERVER")
    private val scenario = JSONObject(SharedFixtures.read("live/scenario.json"))

    private fun api() = SealbookApi(
        HttpClient(File(System.getenv("SEALBOOK_E2E_CERT")!!).readText(), emptyList(), emptyList(), 30u),
    )

    /** Puts every session past the server's recent-login window. */
    private fun ageSessions() {
        val sqlite = ProcessBuilder(
            "sqlite3",
            "-cmd",
            ".timeout 5000",
            System.getenv("SEALBOOK_E2E_DB")!!,
            "UPDATE sessions SET created_at = created_at - 301",
        ).redirectErrorStream(true).start()
        val output = sqlite.inputStream.bufferedReader().readText()
        assertEquals(output, 0, sqlite.waitFor())
    }

    @Test
    fun aSlowPhraseCheckDoesNotFailARotation() {
        assumeTrue("no SEALBOOK_E2E_SERVER", server != null)
        runBlocking {
            val password = scenario.getString("password")
            val auth = AuthClient(api())
            val username = "droid" + UUID.randomUUID().toString().replace("-", "").take(10)
            val session = auth.register(server!!, username, password).session
            val before = session.collectionKey

            val rotation = auth.rotateVault(session, emptyList(), password, { ageSessions() })

            assertEquals(rotation.collectionKey, session.collectionKey)
            assertNotEquals(before, session.collectionKey)
            assertEquals(session.token, session.state.sessionToken)
            VaultClient(api(), session).listSealed()
        }
    }

    @Test
    fun aSlowPhraseCheckDoesNotFailARecovery() {
        assumeTrue("no SEALBOOK_E2E_SERVER", server != null)
        runBlocking {
            val password = scenario.getString("password")
            val auth = AuthClient(api())
            val username = "droid" + UUID.randomUUID().toString().replace("-", "").take(10)
            val phrase = auth.register(server!!, username, password).phrase

            val recovered = auth.recover(server, username, phrase, password) { ageSessions() }

            assertNotEquals(phrase, recovered.phrase)
            assertNull(recovered.session.rotationOwed)
            VaultClient(api(), recovered.session).listSealed()
        }
    }
}
