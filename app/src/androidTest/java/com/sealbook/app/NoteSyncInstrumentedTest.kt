package com.sealbook.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.note.NoteSaveState
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.offline.MemoryOfflineStore
import com.sealbook.app.data.offline.OfflineQueue
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.viewmodel.NotesViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** An open note against a real server. Skipped without a `sealbookServer` argument, as in [VaultInstrumentedTest]. */
@RunWith(AndroidJUnit4::class)
class NoteSyncInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val server = InstrumentationRegistry.getArguments().getString("sealbookServer")

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!done()) {
            assertTrue("timed out waiting: $what", System.currentTimeMillis() < deadline)
            Thread.sleep(5)
        }
    }

    @Test
    fun typingOnAfterASaveThatMergedKeepsTheOtherDevicesChange() = runBlocking {
        assumeTrue("no sealbookServer", server != null)
        val password = "correct horse battery staple"
        val auth = AuthClient(SealbookApi())
        val username = "droid" + UUID.randomUUID().toString().replace("-", "").take(10)
        val session = auth.register(server!!, username, password).session
        val other = VaultClient(SealbookApi(), auth.login(session.state, password))

        val owner = ViewModelStore()
        lateinit var viewModel: NotesViewModel
        instrumentation.runOnMainSync {
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = NotesViewModel(session) as T
            }
            viewModel = ViewModelProvider.create(owner, factory)[NotesViewModel::class]
        }
        fun type(body: String) = instrumentation.runOnMainSync { viewModel.editDraft { it.copy(body = body) } }
        fun append(text: String) = instrumentation.runOnMainSync { viewModel.editDraft { it.copy(body = it.body + text) } }
        fun saved() = viewModel.uiState.value.saveState == NoteSaveState.Clean

        try {
            await("the default notebook") { viewModel.uiState.value.notebooks.isNotEmpty() && !viewModel.uiState.value.isLoading }
            instrumentation.runOnMainSync { viewModel.newNote() }
            val id = viewModel.uiState.value.openNoteId!!
            type("first\nmiddle\nlast")
            await("the note to be saved") { saved() }

            val queue = OfflineQueue(MemoryOfflineStore())
            queue.setVault(other.readVault().first)
            val theirs = NoteSerialization.parseNote(id, queue.vault.objects.first { it.id == id }.payload).toDraft()
            queue.queue(id, NOTE_CONTENT_TYPE, false, NoteSerialization.serializeNote(theirs.copy(body = "elsewhere\n${theirs.body}")))
            assertNull(other.flush(queue).stopped)

            append("\nhere")
            await("the merging save") { saved() }
            append(" and on")
            instrumentation.runOnMainSync { viewModel.saveUnsavedDraft() }
            await("the save after it") { saved() }

            val expected = "elsewhere\nfirst\nmiddle\nlast\nhere and on"
            assertEquals(expected, viewModel.uiState.value.draft?.body)
            val notes = other.readAll().objects.filter { it.contentType == NOTE_CONTENT_TYPE }
            assertEquals(listOf(expected), notes.map { NoteSerialization.parseNote(it.id, it.payload).body })
        } finally {
            instrumentation.runOnMainSync { owner.clear() }
            VaultStore.release(session)
        }
    }
}
