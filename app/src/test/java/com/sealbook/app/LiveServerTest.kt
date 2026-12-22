package com.sealbook.app

import com.sealbook.app.data.api.AccountException
import com.sealbook.app.data.api.ApiError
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.NoHandle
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

/** Notes the session tokens sent through [real]. */
private class TokenRecorder(private val real: HttpClient) : HttpClient(NoHandle) {
    val tokens = mutableSetOf<String>()

    override fun serverCertificate() = real.serverCertificate()

    override fun request(method: String, url: String, body: String?, bearer: String?) =
        real.request(method, url, body, bearer).also { bearer?.let(tokens::add) }
}

/**
 * The live-server scenario in `fixtures/live/scenario.json`, through the native
 * library under a JVM. Skipped unless `scripts/e2e-hosts.sh` set the server.
 */
class LiveServerTest {

    private val server: String? = System.getenv("SEALBOOK_E2E_SERVER")
    private val scenario = JSONObject(SharedFixtures.read("live/scenario.json"))

    private fun http(): HttpClient =
        HttpClient(File(System.getenv("SEALBOOK_E2E_CERT")!!).readText(), emptyList(), emptyList(), 30u)

    private fun api() = SealbookApi(http())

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
    fun checkingThePasswordLeavesNoSessionBehind() {
        assumeTrue("no SEALBOOK_E2E_SERVER", server != null)
        runBlocking {
            val password = scenario.getString("password")
            val username = "droid" + UUID.randomUUID().toString().replace("-", "").take(10)
            val open = AuthClient(api()).register(server!!, username, password).session
            val recorder = TokenRecorder(http())
            val auth = AuthClient(SealbookApi(recorder))

            val checked = auth.checkPassword(open.state, password)

            assertNull(checked.sessionToken)
            val token = recorder.tokens.single()
            val refused = assertThrows(ApiError::class.java) {
                runBlocking { VaultClient(api(), open.copy(token = token)).listSealed() }
            }
            assertEquals(401, refused.status)
            VaultClient(api(), open).listSealed()

            assertThrows(AccountException::class.java) {
                runBlocking { auth.checkPassword(open.state, scenario.getString("wrong_password")) }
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

    @Test
    fun mergesAnOfflineEditWithAnotherSessionsAndCopiesAConflictingOne() {
        assumeTrue("no SEALBOOK_E2E_SERVER", server != null)
        runBlocking {
            val offline = scenario.getJSONObject("offline")
            val base = offline.getJSONObject("base")
            val password = scenario.getString("password")
            val auth = AuthClient(api())
            val name = "droid" + UUID.randomUUID().toString().replace("-", "").take(10)
            val session = auth.register(server!!, name, password).session
            val here = VaultClient(api(), session)
            val queue = OfflineQueue(MemoryOfflineStore())
            val id = UUID.randomUUID().toString()

            suspend fun stored(client: VaultClient = here): String =
                client.readAll().objects.first { it.id == id }.payload

            fun edited(raw: String, title: String? = null, body: String? = null): String {
                val note = NoteSerialization.parseNote(id, raw)
                return NoteSerialization.serializeNote(
                    NoteDraft(
                        title = title ?: note.title,
                        body = body ?: note.body,
                        notebookId = note.notebookId,
                        createdAt = note.createdAt,
                        raw = raw,
                    ),
                )
            }

            // Another session for the account, with its own copy and queue.
            val other = VaultClient(api(), auth.login(session.state, password))
            suspend fun elsewhere(raw: String, title: String? = null, body: String? = null) {
                val otherQueue = OfflineQueue(MemoryOfflineStore())
                otherQueue.setVault(other.readVault().first)
                otherQueue.queue(id, NOTE_CONTENT_TYPE, false, edited(raw, title, body))
                assertNull(other.flush(otherQueue).stopped)
            }

            queue.queue(
                id,
                NOTE_CONTENT_TYPE,
                false,
                NoteSerialization.serializeNote(NoteDraft(title = base.getString("title"), body = base.getString("body"))),
            )
            assertNull(here.flush(queue).stopped)

            // Queued while unsent, as an offline edit is, then sent after the
            // other session has written.
            var before = stored()
            queue.queue(id, NOTE_CONTENT_TYPE, false, edited(before, title = offline.getString("local_title")))
            elsewhere(before, body = offline.getString("remote_body"))
            assertNull(here.flush(queue).stopped)
            val merged = NoteSerialization.parseNote(id, stored())
            assertEquals(offline.getString("local_title"), merged.title)
            assertEquals(offline.getString("remote_body"), merged.body)

            before = stored()
            queue.queue(id, NOTE_CONTENT_TYPE, false, edited(before, title = offline.getString("conflict_local_title")))
            elsewhere(before, title = offline.getString("conflict_remote_title"))
            assertNull(here.flush(queue).stopped)
            val notes = here.readAll().objects
                .filter { it.contentType == NOTE_CONTENT_TYPE }
                .map { NoteSerialization.parseNote(it.id, it.payload) }
            assertEquals(offline.getString("conflict_remote_title"), notes.first { it.id == id }.title)
            val copies = notes.filter { it.title.startsWith(offline.getString("copy_title_prefix")) }
            assertEquals(1, copies.size)
            assertEquals(offline.getString("remote_body"), copies[0].body)
        }
    }
}
