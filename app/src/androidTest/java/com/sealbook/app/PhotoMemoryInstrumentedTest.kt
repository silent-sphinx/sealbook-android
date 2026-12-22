package com.sealbook.app

import android.app.Application
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.data.api.SealbookHttp
import com.sealbook.app.data.model.Session
import com.sealbook.app.viewmodel.AuthViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.sealbook_core.CoreNoteAttachment
import java.util.UUID

/**
 * Opens a photo, then locks.
 *
 * Takes the runner arguments [SignOutDuringSignInTest] does, and is skipped
 * without them.
 */
@RunWith(AndroidJUnit4::class)
class PhotoMemoryInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val arguments = InstrumentationRegistry.getArguments()
    private val server = arguments.getString("sealbookServer")
    private lateinit var auth: AuthViewModel

    @Before
    fun register() {
        assumeTrue("no sealbookServer", server != null)
        arguments.getString("sealbookCa")?.let {
            SealbookHttp.trust(CustomCa.parse(Base64.decode(it, Base64.DEFAULT)))
        }
        onMain { auth = AuthViewModel(app) }
        onMain {
            auth.updateServerUrl(server!!)
            auth.register("photo" + UUID.randomUUID().toString().take(8), "correct horse battery staple")
        }
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (auth.uiState.value.currentSession == null) {
            assertTrue("timed out registering, ${auth.uiState.value.errorMessage}", System.currentTimeMillis() < deadline)
            Thread.sleep(20)
        }
    }

    @After
    fun clean() {
        if (!::auth.isInitialized) return
        onMain { auth.signOut() }
        SealbookHttp.trust(null)
    }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    /** Nothing listens on this port, so only a copy in memory can answer. */
    private fun Session.withoutServer() = copy(state = state.copy(server = "https://127.0.0.1:1"))

    @Test
    fun aLockForgetsThePhotosThatWereOpened() = runBlocking {
        val session = auth.uiState.value.currentSession!!
        val photo = ByteArray(5_000) { it.toByte() }
        val uploaded = AttachmentClient(session).upload(photo)
        val attachment = CoreNoteAttachment(
            id = uploaded.plan.attachmentId,
            filename = "photo.jpg",
            mimeType = "image/jpeg",
            byteSize = photo.size.toULong(),
            width = null,
            height = null,
            adk = uploaded.plan.key,
            contentHash = uploaded.contentHash,
            chunkSize = uploaded.plan.chunkSize,
            chunkCount = uploaded.plan.chunkCount,
            displayWidth = null,
            thumbnail = null,
            extra = "{}",
        )
        val offline = AttachmentClient(session.withoutServer())
        AttachmentClient(session).download(attachment)
        assertArrayEquals("the photo was not kept while unlocked", photo, offline.download(attachment))

        onMain { auth.lock() }

        assertThrows(ApiError::class.java) { runBlocking { offline.download(attachment) } }
        Unit
    }

    private companion object {
        const val WAIT_MS = 15_000L
    }
}
