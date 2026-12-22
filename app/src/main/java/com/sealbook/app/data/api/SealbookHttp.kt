package com.sealbook.app.data.api

import android.content.Context
import com.sealbook.app.data.storage.DeviceStorage
import java.security.KeyStore
import java.security.cert.X509Certificate
import uniffi.sealbook_android.HttpClient

/**
 * The one HTTP client the app makes requests through.
 *
 * Requests do not go through the platform's TLS stack. A Sealbook server
 * negotiates TLS 1.3 with `X25519MLKEM768` and refuses every other key exchange,
 * and Android's stack does not offer that group, so a request made through it is
 * rejected at the ClientHello before any certificate is seen. This client is
 * rustls, inside the same native library the app already uses for the protocol's
 * cryptography, so the handshake depends on Sealbook's own Rust rather than on
 * what a given device happens to support.
 *
 * One consequence worth knowing: `network_security_config.xml` no longer governs
 * the app's own traffic, because that file configures the platform stack. The
 * trust anchors are set here instead: a [CustomCa] the user chose in the app for
 * the current server, and nothing else, or without one the bundled public roots,
 * the device's system CAs only, and the debug build's development certificate.
 * CAs installed in the device's user or MDM store are left out, so one cannot
 * intercept the sync connection.
 */
object SealbookHttp {

    /** Matches the timeouts the previous OkHttp client used. */
    private const val TIMEOUT_SECONDS = 30u

    private const val ATTACHMENT_TIMEOUT_SECONDS = 120u

    @Volatile
    private var client: HttpClient? = null

    @Volatile
    private var attachmentClient: HttpClient? = null

    @Volatile
    private var debugPem: String? = null

    @Volatile
    private var customCa: CustomCa? = null

    /**
     * Picks up `res/raw/cert.pem` when the build variant ships one.
     *
     * Only debug builds do, which is what keeps a development certificate out of
     * a release: the resource is simply absent there, and the lookup returns
     * nothing.
     */
    fun init(context: Context) {
        val id = context.resources.getIdentifier("cert", "raw", context.packageName)
        debugPem = if (id == 0) null else runCatching {
            context.resources.openRawResource(id).use { it.readBytes().decodeToString() }
        }.getOrNull()
        val storage = DeviceStorage(context)
        // Validated when it was saved, so a failure here is a corrupted store; the
        // server then fails its handshake and the user can choose the CA again.
        customCa = storage.currentServer()?.let(storage::loadCa)?.let {
            runCatching { CustomCa.parse(it.toByteArray()) }.getOrNull()
        }
    }

    /**
     * Trusts [ca] from the next request on, in place of any CA trusted before.
     * Requests already under way finish on the client they started with.
     */
    fun trust(ca: CustomCa?) {
        synchronized(this) {
            customCa = ca
            client = null
            attachmentClient = null
        }
    }

    /** Built on first use, since reading the device trust store is slow. */
    fun client(): HttpClient =
        client ?: synchronized(this) {
            client ?: HttpClient(debugPem, deviceRoots(), chosenRoots(), TIMEOUT_SECONDS).also { client = it }
        }

    /** As [client], with the web's two-minute timeout for 4 MiB attachment chunks. */
    fun attachmentClient(): HttpClient =
        attachmentClient ?: synchronized(this) {
            attachmentClient ?: HttpClient(debugPem, deviceRoots(), chosenRoots(), ATTACHMENT_TIMEOUT_SECONDS)
                .also { attachmentClient = it }
        }

    /**
     * A client that leaves a chosen CA out, to ask whether a server that CA does
     * not vouch for has moved to a public certificate. Only for a request that
     * carries nothing private.
     */
    fun publicClient(): HttpClient = HttpClient(null, deviceRoots(), emptyList(), TIMEOUT_SECONDS)

    private fun chosenRoots(): List<ByteArray> = customCa?.der.orEmpty()

    private fun deviceRoots(): List<ByteArray> = runCatching {
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        // system: aliases only. A user-installed or MDM CA (user: alias) would
        // otherwise be trusted for the sync connection.
        store.aliases().toList().filter { it.startsWith("system:") }.mapNotNull {
            (store.getCertificate(it) as? X509Certificate)?.encoded
        }
    }.getOrDefault(emptyList())
}
