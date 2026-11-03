package com.sealbook.app

import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.export.AccountExport
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.model.TASK_CONTENT_TYPE
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.offline.MemoryOfflineStore
import com.sealbook.app.data.offline.OfflineQueue
import com.sealbook.app.data.task.TaskRules
import java.time.Instant
import java.time.ZoneId
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.openObject
import uniffi.sealbook_core.CoreExportObject

/** Writes as the app does: queued, then sent through the flush. */
private class Writer(private val client: VaultClient) {
    private val queue = OfflineQueue(MemoryOfflineStore())

    suspend fun put(id: String, contentType: String, payload: String, tombstone: Boolean = false) {
        queue.queue(id, contentType, tombstone, payload)
        val report = client.flush(queue)
        check(report.stopped == null && report.refused.isEmpty()) { "write not sent: $report" }
    }
}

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

            val client = VaultClient(api(), registered.session)
            val vault = Writer(client)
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
            check(client, first.state.collectionId, first.collectionKey)

            val again = auth.login(first.state, password)
            check(VaultClient(api(), again), again.state.collectionId, again.collectionKey)
            assertThrows(Exception::class.java) {
                runBlocking { auth.login(first.state, scenario.getString("wrong_password")) }
            }
        }
    }

    @Test
    fun restoresAnExportIntoAnotherAccountInBatches() {
        assumeTrue("no SEALBOOK_E2E_SERVER", server != null)
        runBlocking {
            val password = scenario.getString("password")
            val auth = AuthClient(api())
            fun name() = "droid" + UUID.randomUUID().toString().replace("-", "").take(10)

            // More than one batch's worth, so the restore crosses a batch boundary.
            val source = auth.register(server!!, name(), password).session
            val written = (0 until 300).map {
                CoreExportObject(
                    UUID.randomUUID().toString(),
                    NOTE_CONTENT_TYPE,
                    NoteSerialization.serializeNote(NoteDraft(title = "Note $it", body = "body $it")),
                )
            }
            VaultClient(api(), source).putAll(written)
            val exported = VaultClient(api(), source).readAll()
            assertEquals(300, exported.objects.count { it.contentType == NOTE_CONTENT_TYPE })
            val restore = AccountExport.parse(AccountExport.build(source.state, exported))

            val target = auth.register(server, name(), password).session
            val vault = VaultClient(api(), target)
            val before = vault.liveIds()
            vault.putAll(restore.objects.filter { it.id !in before })
            val restored = VaultClient(api(), target).readAll().objects
                .filter { it.contentType == NOTE_CONTENT_TYPE }
                .associate { it.id to it.payload }
            assertEquals(written.associate { it.id to it.payload }, restored)
            assertTrue(vault.liveIds().containsAll(written.map { it.id }))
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

    @Test
    fun ticksARecurringTaskAndCarriesItThroughAnExport() {
        assumeTrue("no SEALBOOK_E2E_SERVER", server != null)
        runBlocking {
            val password = scenario.getString("password")
            val auth = AuthClient(api())
            val name = "droid" + UUID.randomUUID().toString().replace("-", "").take(10)
            val session = auth.register(server!!, name, password).session
            val vault = Writer(VaultClient(api(), session))
            val parentId = UUID.randomUUID().toString()
            val childId = UUID.randomUUID().toString()
            val now = "2026-11-02T09:00:00Z"
            vault.put(
                parentId,
                TASK_CONTENT_TYPE,
                TaskRules.serializeTask(
                    TaskRules.draftOf(
                        TaskRules.parseTask(
                            parentId,
                            """{"title":"Water plants","dueDate":"2026-11-02","recurrence":{"frequency":"weekly"}}""",
                        ),
                    ),
                    now,
                ),
            )
            vault.put(
                childId,
                TASK_CONTENT_TYPE,
                TaskRules.serializeTask(
                    TaskRules.draftOf(
                        TaskRules.parseTask(childId, """{"title":"Feed","parentId":"$parentId","done":true}"""),
                    ),
                    now,
                ),
            )

            suspend fun tasks() = VaultClient(api(), session).readAll().objects
                .filter { it.contentType == TASK_CONTENT_TYPE }
                .map { TaskRules.parseTask(it.id, it.payload) }

            val stored = tasks()
            val tick = TaskRules.tick(
                stored.first { it.id == parentId },
                stored,
                Instant.parse(now),
                ZoneId.of("UTC"),
            )
            vault.put(parentId, TASK_CONTENT_TYPE, TaskRules.serializeTask(tick.draft, now))
            for (write in tick.reopened) vault.put(write.id, TASK_CONTENT_TYPE, TaskRules.serializeTask(write.draft, now))

            val after = tasks().associateBy { it.id }
            assertEquals("2026-11-09", after.getValue(parentId).dueDate)
            assertFalse(after.getValue(parentId).done)
            assertEquals("2026-11-02", after.getValue(parentId).recurrenceAnchor)
            assertFalse(after.getValue(childId).done)

            val read = TaskRules.readImport(TaskRules.exportFile(after.values.toList(), emptyList(), now))
            assertEquals(listOf(parentId, childId), read.tasks.map { it.sourceId })
            assertEquals(parentId, read.tasks[1].draft.parentId)
        }
    }
}
