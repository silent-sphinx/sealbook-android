package com.sealbook.app

import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.note.NoteSerialization
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.openObject

/**
 * The live-server scenario in `fixtures/live/scenario.json`, through the native
 * library under a JVM. Skipped unless `scripts/e2e-hosts.sh` set the server.
 */
class LiveServerTest {

    private val server: String? = System.getenv("SEALBOOK_E2E_SERVER")
    private val scenario = JSONObject(SharedFixtures.read("live/scenario.json"))

    private fun api(): SealbookApi {
        val pem = File(System.getenv("SEALBOOK_E2E_CERT")!!).readText()
        return SealbookApi(HttpClient(pem, 30u))
    }

    @Test
    fun registersWritesReadsBackAndSignsInAgain() {
        assumeTrue("no SEALBOOK_E2E_SERVER", server != null)
        runBlocking {
            val password = scenario.getString("password")
            val auth = AuthClient(api())
            val username = "droid" + UUID.randomUUID().toString().replace("-", "").take(10)
            val registered = auth.register(server!!, username, password)
            assertEquals(
                scenario.getInt("phrase_words"),
                registered.phrase.trim().split(Regex("\\s+")).size,
            )

            val vault = VaultClient(api(), registered.session)
            val contacts = scenario.getJSONArray("contacts")
            val ids = (0 until contacts.length()).associate {
                val name = contacts.getString(it)
                val id = UUID.randomUUID().toString()
                vault.put(
                    id,
                    JSCONTACT_CONTENT_TYPE,
                    ContactSerialization.serializeCard(ContactDraft(name = name)),
                )
                name to id
            }
            val note = scenario.getJSONObject("note")
            vault.put(
                UUID.randomUUID().toString(),
                NOTE_CONTENT_TYPE,
                NoteSerialization.serializeNote(
                    NoteDraft(title = note.getString("title"), body = note.getString("body")),
                ),
            )
            vault.put(
                ids.getValue(scenario.getString("deleted_contact")),
                JSCONTACT_CONTENT_TYPE,
                "",
                tombstone = true,
            )

            val expect = scenario.getJSONObject("expect")
            suspend fun check(client: VaultClient, collectionId: String, key: String) {
                val rows = client.listSealed()
                assertEquals(expect.getInt("live_objects"), rows.count { !it.tombstone })
                assertEquals(1, rows.count { it.tombstone })
                val opened = rows.filter { !it.tombstone }.map {
                    openObject(key, it.id, collectionId, it.nonce, it.ciphertext, it.paddedSize)
                }
                val names = opened.filter { it.contentType == JSCONTACT_CONTENT_TYPE }
                    .map { ContactSerialization.parseCard("x", it.payload).name }
                assertEquals(listOf("Ada Lovelace"), names)
                val notes = opened.filter { it.contentType == NOTE_CONTENT_TYPE }
                    .map { NoteSerialization.parseNote("x", it.payload) }
                assertEquals(
                    listOf(note.getString("title") to note.getString("body")),
                    notes.map { it.title to it.body },
                )
            }
            val first = registered.session
            check(vault, first.state.collectionId, first.collectionKey)

            val again = auth.login(first.state, password)
            check(VaultClient(api(), again), again.state.collectionId, again.collectionKey)
            assertThrows(Exception::class.java) {
                runBlocking { auth.login(first.state, scenario.getString("wrong_password")) }
            }
        }
    }

    @Test
    fun renamesSignsInUnderTheNewNameThenDeletes() {
        assumeTrue("no SEALBOOK_E2E_SERVER", server != null)
        runBlocking {
            val password = scenario.getString("password")
            val auth = AuthClient(api())
            fun name() = "droid" + UUID.randomUUID().toString().replace("-", "").take(10)
            val registered = auth.register(server!!, name(), password)
            val renamedTo = name()

            val renamed = auth.changeUsername(registered.session, renamedTo, password)
            assertEquals(renamedTo, renamed.username)
            assertThrows(Exception::class.java) {
                runBlocking { auth.login(registered.session.state, password) }
            }

            val signedIn = auth.login(renamed, password)
            assertThrows(Exception::class.java) {
                runBlocking { auth.deleteAccount(signedIn, scenario.getString("wrong_password")) }
            }
            auth.deleteAccount(signedIn, password)
            assertThrows(Exception::class.java) {
                runBlocking { auth.login(renamed, password) }
            }
        }
    }
}
