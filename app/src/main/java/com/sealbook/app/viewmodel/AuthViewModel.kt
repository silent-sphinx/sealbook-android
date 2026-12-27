package com.sealbook.app.viewmodel

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import com.sealbook.app.reminders.ReminderScheduler
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.PasswordPolicy
import com.sealbook.app.data.PhraseGate
import com.sealbook.app.data.SecretClipboard
import com.sealbook.app.data.Sessions
import com.sealbook.app.data.UnlockRules
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.CertificateChange
import com.sealbook.app.data.api.CertificateChangedException
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.SealbookHttp
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.api.JoinPairing
import com.sealbook.app.data.api.PairJoinStep
import com.sealbook.app.data.api.pairJoinStep
import com.sealbook.app.data.devices.DeviceLabels
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.data.storage.AutoLockStore
import com.sealbook.app.data.storage.BiometricUnlockStore
import com.sealbook.app.data.storage.DeviceStorage
import com.sealbook.app.data.storage.SignedOutDevice
import com.sealbook.app.data.storage.ViewSelectionStore
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.offline.ChunkCache
import com.sealbook.app.data.offline.OfflineStore
import com.sealbook.app.sync.SealbookContactSources
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.sealbook_android.*
import uniffi.sealbook_core.CoreDeviceSecrets
import uniffi.sealbook_core.CoreRosterPin
import javax.crypto.Cipher

data class PairState(
    /** The eight words this device shows. */
    val pairCode: String,
    /** The same code, as the QR code holds it. */
    val qrText: String,
    val username: String = "",
    val isReady: Boolean = false,
    /** The pairing this device asked to join, with its secret half of the run. */
    val joining: JoinPairing? = null,
    /**
     * The roster pin the approving device sealed for this device. Set once
     * approved, and this device's root of trust for the account's devices.
     */
    val pin: CoreRosterPin? = null,
)

data class AuthUiState(
    val serverUrl: String = "",
    val enrolledDevice: DeviceState? = null,
    val currentSession: Session? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val recoveryPhrase: String? = null,
    /** The replacement phrase a recovery waits on the user to confirm, before anything is sent. */
    val phraseToConfirm: String? = null,
    val pairState: PairState? = null,
    val serverCheck: ServerCheckState = ServerCheckState(),
    /** The certificate trusted for [serverUrl] besides the public roots, if the user chose one. */
    val customCa: CustomCa? = null,
    val biometric: BiometricUnlockState = BiometricUnlockState(),
    /** Set when the session was opened from this device's vault copy. */
    val offlineNotice: String? = null,
    /** Writes queued on this device, which a sign-out would lose. */
    val queuedChanges: Int = 0,
    /**
     * Set by registration and cleared when the welcome is finished, so a new
     * account is set up once. Recovery reaches the same phrase screen but never
     * sets it: a recovered account has already been set up.
     */
    val isNewAccount: Boolean = false,
    /** Minutes idle before the vault locks; 0 never locks. */
    val autoLockMinutes: Int = AutoLockStore.DEFAULT_MINUTES,
    /** The name the unlock screen shows, empty while none is set, or null to show the account name. */
    val lockName: String? = null,
    /** A server certificate change waiting on the user before anything is sent. */
    val certificateChange: CertificateChange? = null,
)

/**
 * Fingerprint unlock, as the settings screen and the unlock screen see it.
 *
 * [awaitingPrompt] is the one step the view model cannot take itself: the password has
 * been checked against the server and the fingerprint prompt has to run on an activity
 * before the password can be sealed.
 */
data class BiometricUnlockState(
    val isEnrolled: Boolean = false,
    val isBusy: Boolean = false,
    val awaitingPrompt: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
)

data class ServerCheckState(
    val isChecking: Boolean = false,
    val isReachable: Boolean? = null,
    val message: String? = null,
)

private fun Throwable.certificateChange(): CertificateChange? = (this as? CertificateChangedException)?.change

private fun networkErrorMessage(error: Throwable): String {
    val chain = generateSequence(error) { it.cause }.toList()
    val detail = chain.firstOrNull { !it.message.isNullOrBlank() }?.message
    val type = chain.firstOrNull()?.javaClass?.simpleName ?: "Error"
    return "$type${if (detail.isNullOrBlank()) "" else ": $detail"}"
}

/** Core takes these as UUIDs and replaces them with the server's at login. */
private const val UNKNOWN_ID = "00000000-0000-0000-0000-000000000000"

private const val OFFLINE_NOTICE =
    "The server could not be reached. Changes are kept on this device and sync once it can be."

class AuthViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = DeviceStorage(application)

    /**
     * Gives a session somewhere durable to write its pins.
     *
     * A roster or manifest pin that moved has to survive the app closing, or
     * reopening it would be a way to rewind the high-water mark and accept a
     * device list the user never confirmed.
     */
    private fun persisting(session: Session): Session = session.apply {
        persistState = { storage.save(it) }
        loadServerPosture = storage::loadPosture
        saveServerPosture = storage::savePosture
        loadServerCert = storage::loadCert
        saveServerCert = storage::saveCert
        forgetServerCert = storage::forgetCert
        hasChosenCa = { storage.loadCa(it) != null }
        offlineStore = localCopy
        driveChunks = driveChunks()
        storage.save(state)
    }

    /**
     * A session over this device's vault copy. No token and no collection key, so
     * its writes queue until [reconnect] signs in again.
     */
    private fun offlineSession(device: DeviceState): Session? {
        if (!localCopy.hasVault) return null
        return Session(state = device, collectionKey = "", token = "").apply {
            this.offline = true
            persistState = { storage.save(it) }
            loadServerPosture = storage::loadPosture
            saveServerPosture = storage::savePosture
            loadServerCert = storage::loadCert
            saveServerCert = storage::saveCert
            forgetServerCert = storage::forgetCert
            hasChosenCa = { storage.loadCa(it) != null }
            offlineStore = localCopy
            driveChunks = driveChunks()
        }
    }

    /** Whether [password] matches the check from this device's last sign-in; null when there is none. */
    private fun localMatch(device: DeviceState, password: String): Boolean? {
        val record = storage.loadPasswordCheck() ?: return null
        return passwordCheckMatches(record, password, UnlockRules.checkContext(device))
    }

    /**
     * Seals a check of [password] once the server has accepted it, so the next
     * unlock can open the vault copy before the server answers. Best effort: a
     * device without one waits for the server instead.
     */
    private fun rememberPassword(state: DeviceState, password: String) {
        viewModelScope.launch(Dispatchers.Default) {
            try {
                storage.savePasswordCheck(state.deviceId, passwordCheckSeal(password, UnlockRules.checkContext(state)))
            } catch (t: Throwable) {
                Log.w("SealbookAuth", "the password check could not be stored", t)
            }
        }
    }

    /**
     * Opens the vault for [password].
     *
     * A password that matches this device's check opens the vault copy at once,
     * and the caller signs in behind it with [connectBehind]. Otherwise the
     * server decides, and nothing opens without it: a copy opened on a password
     * nobody checked would make the server's refusal meaningless.
     */
    private suspend fun unlock(device: DeviceState, password: String): Session {
        val matches = withContext(Dispatchers.Default) { localMatch(device, password) }
        if (matches == true) offlineSession(device)?.let { return it }
        val session = try {
            withContext(Dispatchers.IO) { persisting(auth.login(device, password)) }
        } catch (error: Exception) {
            if (!UnlockRules.unreachable(error) || !localCopy.hasVault) throw error
            throw IOException(
                if (matches == false) {
                    "That is not the password last used on this device, and the server can't be reached to check it."
                } else {
                    "The server can't be reached. This device has to sign in with it once before it can unlock offline."
                },
                error,
            )
        }
        rememberPassword(session.state, password)
        return session
    }

    /** The background sign-in for a session opened from the vault copy, while one runs. */
    private var connectJob: Job? = null

    /** The next sign-in retry for an offline session, waiting out its backoff. */
    private var retryJob: Job? = null

    /**
     * Signs [session], opened from the vault copy, in with the server and hands
     * every screen the connection. Failing for now leaves the copy open and
     * tries again after a backoff, or sooner when the network returns or the
     * user syncs; a refusal locks. [attempt] counts the failures so far.
     */
    private fun connectBehind(session: Session, password: String, attempt: Int = 0) {
        if (connectJob?.isActive == true) return
        retryJob?.cancel()
        val vault = VaultStore.of(session)
        vault.connecting(true)
        connectJob = viewModelScope.launch {
            try {
                val fresh = withContext(Dispatchers.IO) { persisting(auth.login(session.state, password)) }
                if (_uiState.value.currentSession !== session) {
                    // Locked while signing in, so the new token is not wanted.
                    revoke(fresh)
                    return@launch
                }
                vault.reconnect(fresh)
                reconnectPassword = null
                _uiState.update { it.copy(offlineNotice = null) }
            } catch (t: Throwable) {
                if (_uiState.value.currentSession !== session) return@launch
                vault.connecting(false)
                if (UnlockRules.retryLater(t)) {
                    reconnectPassword = password
                    _uiState.update { it.copy(offlineNotice = OFFLINE_NOTICE) }
                    retryJob = viewModelScope.launch {
                        delay(UnlockRules.reconnectDelayMs(attempt))
                        if (_uiState.value.currentSession === session && session.offline) {
                            connectBehind(session, password, attempt + 1)
                        }
                    }
                } else {
                    refusedBehind(t)
                }
            }
        }
    }

    /**
     * Locks after the server refused a sign-in the vault copy was already open
     * for. A refused password means it was changed on another device, so the
     * check and the fingerprint enrollment holding it both go.
     */
    private fun refusedBehind(error: Throwable) {
        lock()
        val stale = error is ApiError && error.status == 401
        val hadFingerprint = biometrics.isEnrolled
        if (stale) {
            storage.clearPasswordCheck()
            biometrics.clear()
        }
        _uiState.update {
            it.copy(
                certificateChange = error.certificateChange(),
                errorMessage = when {
                    stale && hadFingerprint ->
                        "Your password was changed on another device. Fingerprint unlock is off; unlock with the new password."
                    stale -> "Your password was changed on another device. Unlock with the new password."
                    else -> error.message ?: "The server refused the sign-in"
                },
                biometric = it.biometric.copy(isEnrolled = biometrics.isEnrolled),
            )
        }
    }

    private fun revoke(session: Session) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api.revokeSession(session.state.server, session.token) }
            } catch (_: Throwable) {
                // The server expires an unused token on its own.
            }
        }
    }

    /**
     * Signs an offline session in again and hands every screen the connection,
     * or sends what an online one has queued.
     */
    private fun reconnect() {
        val current = _uiState.value.currentSession ?: return
        if (!current.offline) {
            VaultStore.of(current).sync()
            return
        }
        connectBehind(current, reconnectPassword ?: return)
    }

    /**
     * The user asked to sync: an offline session tries signing in at once
     * rather than waiting out its backoff, and an online one sends and re-reads.
     */
    fun syncNow() {
        val current = _uiState.value.currentSession ?: return
        if (current.offline) {
            connectBehind(current, reconnectPassword ?: return)
        } else {
            VaultStore.of(current).refresh()
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = reconnect()
    }
    /** Replaced at a sign-out, which closes it to whatever the last session still has running. */
    @Volatile
    private var localCopy = OfflineStore(application)

    /** Shared by every session of the account, and replaced once a sign-out has closed it. */
    private var openChunks: ChunkCache? = null

    @Synchronized
    private fun driveChunks(): ChunkCache =
        openChunks ?: ChunkCache(File(getApplication<Application>().noBackupFilesDir, ChunkCache.DIR)).also { openChunks = it }

    @Synchronized
    private fun forgetDriveChunks() {
        driveChunks().close()
        openChunks = null
    }
    private var reconnectPassword: String? = null
    private val connectivity = application.getSystemService(ConnectivityManager::class.java)

    private fun queuedChanges(): Int =
        runCatching { localCopy.loadOutbox().let { it.writes.size + it.failed.size } }.getOrDefault(0)

    override fun onCleared() {
        runCatching { connectivity?.unregisterNetworkCallback(networkCallback) }
        // The app was closed. Nothing here is left to lock the vault, or to sign an offline session in.
        val state = _uiState.value
        val session = state.currentSession ?: return
        val minutes = state.autoLockMinutes
        if (session.offline) {
            Sessions.close(session)
        } else {
            Sessions.closed.keep(session, lockAt = if (minutes == 0) null else lastInteraction + minutes * 60_000L)
        }
    }
    private val biometrics = BiometricUnlockStore(application)
    private val autoLock = AutoLockStore(application)

    /** Elapsed realtime, which keeps counting while the device sleeps. */
    @Volatile
    private var lastInteraction = SystemClock.elapsedRealtime()
    private val api = SealbookApi()
    private val auth = AuthClient(
        api,
        loadPosture = storage::loadPosture,
        savePosture = storage::savePosture,
        loadCert = storage::loadCert,
        saveCert = storage::saveCert,
        forgetCert = storage::forgetCert,
        hasChosenCa = { storage.loadCa(it) != null },
    )
    private val storedDevice = storage.load()

    /** Held only between a verified password and the fingerprint that seals it. */
    private var pendingBiometricPassword: String? = null

    private val _uiState = MutableStateFlow(
        AuthUiState(
            serverUrl = storedDevice?.server ?: storage.loadServer() ?: "",
            enrolledDevice = storedDevice,
            customCa = savedCa(storedDevice?.server ?: storage.loadServer()),
            biometric = BiometricUnlockState(isEnrolled = biometrics.isEnrolled),
            queuedChanges = queuedChanges(),
            autoLockMinutes = autoLock.load(),
            lockName = storage.loadLockName(),
        )
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    init {
        runCatching { connectivity?.registerDefaultNetworkCallback(networkCallback) }
        watchIdle()
        watchName()
        if (storedDevice == null) {
            // Earlier versions left contact sync's keys behind at sign-out, and a sign-out can be cut short.
            SealbookContactSources.signOut(application)
            // A restored copy cannot be read, and an unreadable queue would fail the next sign-in.
            localCopy.clear()
        }
    }

    /**
     * Locks once the open session has gone [AuthUiState.autoLockMinutes] without a
     * touch. A delay stops counting in deep sleep, so [lockIfIdle] covers the
     * return to the foreground.
     */
    private fun watchIdle() {
        viewModelScope.launch {
            _uiState
                .map { it.currentSession to it.autoLockMinutes }
                .distinctUntilChanged { a, b -> a.first === b.first && a.second == b.second }
                .collectLatest { (session, minutes) ->
                    if (session == null || minutes == 0) return@collectLatest
                    lastInteraction = SystemClock.elapsedRealtime()
                    while (!lockIfIdle()) {
                        delay(idleRemainingMillis(minutes).coerceAtLeast(1_000L))
                    }
                }
        }
    }

    /**
     * Keeps the unlock screen's copy of the name in step with the vault. Settings
     * with no payload behind them are the defaults a lock leaves, which say
     * nothing about the name.
     */
    private fun watchName() {
        viewModelScope.launch {
            AccountSettingsStore.settings.collect { settings ->
                if (AccountSettingsStore.raw == null) return@collect
                val kept = storage.updateLockName(settings.displayName.orEmpty())
                _uiState.update { it.copy(lockName = kept) }
            }
        }
    }

    fun setShowNameWhenLocked(show: Boolean) {
        val name = if (show) AccountSettingsStore.settings.value.displayName.orEmpty() else null
        storage.saveLockName(name)
        _uiState.update { it.copy(lockName = name) }
    }

    private fun idleRemainingMillis(minutes: Int): Long =
        minutes * 60_000L - (SystemClock.elapsedRealtime() - lastInteraction)

    fun noteInteraction() {
        lastInteraction = SystemClock.elapsedRealtime()
    }

    /** Locks when the timeout has passed; true when there is no session left open. */
    fun lockIfIdle(): Boolean {
        val state = _uiState.value
        if (state.currentSession == null) return true
        if (state.autoLockMinutes == 0 || idleRemainingMillis(state.autoLockMinutes) > 0) return false
        lock()
        return true
    }

    fun setAutoLockMinutes(minutes: Int) {
        if (minutes !in AutoLockStore.OPTIONS) return
        autoLock.save(minutes)
        _uiState.update { it.copy(autoLockMinutes = minutes) }
    }

    fun updateServerUrl(url: String) {
        val normalized = url.trim().removeSuffix("/")
        storage.saveServer(normalized)
        _uiState.update { state ->
            state.enrolledDevice?.let { device ->
                val updatedDevice = device.copy(server = normalized)
                storage.save(updatedDevice)
                state.copy(serverUrl = normalized, enrolledDevice = updatedDevice)
            } ?: state.copy(serverUrl = normalized)
        }
    }

    private fun savedCa(server: String?): CustomCa? =
        server?.let(storage::loadCa)?.let { runCatching { CustomCa.parse(it.toByteArray()) }.getOrNull() }

    /**
     * Saves [url] once its health endpoint answers, trusting [ca] for it. The
     * check itself runs with [ca] trusted, since a self-signed server cannot be
     * reached without it; a failed check puts back the CA saved before.
     */
    fun checkAndSaveServerUrl(url: String, ca: CustomCa?) {
        val normalized = url.trim().removeSuffix("/")
        val parsed = runCatching { Uri.parse(normalized) }.getOrNull()
        if (normalized.isBlank() || parsed?.scheme !in setOf("http", "https") || parsed?.host.isNullOrBlank()) {
            _uiState.update { it.copy(serverCheck = ServerCheckState(message = "Enter a valid http or https URL.")) }
            return
        }
        // The transport is https-only, so plain http is refused here rather than
        // accepted and then failing at the first request. Loopback stays allowed
        // for local development.
        val loopback = parsed?.host in setOf("localhost", "127.0.0.1", "::1")
        if (parsed?.scheme == "http" && !loopback) {
            _uiState.update {
                it.copy(serverCheck = ServerCheckState(message = "The server address must use https."))
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(serverCheck = ServerCheckState(isChecking = true)) }
            SealbookHttp.trust(ca)
            try {
                api.checkHealth(normalized)
                storage.saveCa(normalized, ca?.pem)
                updateServerUrl(normalized)
                _uiState.update {
                    it.copy(
                        serverCheck = ServerCheckState(isReachable = true, message = "Connection verified."),
                        customCa = ca,
                    )
                }
            } catch (t: Throwable) {
                SealbookHttp.trust(_uiState.value.customCa)
                _uiState.update {
                    it.copy(serverCheck = ServerCheckState(isReachable = false, message = networkErrorMessage(t)))
                }
            }
        }
    }

    fun clearServerCheck() {
        _uiState.update { it.copy(serverCheck = ServerCheckState()) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    /**
     * Trusts the certificate [AuthUiState.certificateChange] describes. A
     * publicly trusted one replaces whatever the user vouched for before, so
     * the public roots are what is checked from now on; any other one becomes
     * the new pin. Nothing is retried: the user signs in again, now over the
     * certificate they accepted.
     */
    fun acceptCertificateChange() {
        val change = _uiState.value.certificateChange ?: return
        when (change.kind) {
            CertificateChange.Kind.CHOSEN_NOW_PUBLIC -> {
                storage.saveCa(change.server, null)
                SealbookHttp.trust(null)
            }
            CertificateChange.Kind.PINNED_NOW_PUBLIC -> storage.forgetCert(change.server)
            CertificateChange.Kind.PINNED_CHANGED -> storage.saveCert(change.server, change.fingerprint)
        }
        _uiState.update {
            it.copy(
                certificateChange = null,
                errorMessage = null,
                customCa = if (change.kind == CertificateChange.Kind.CHOSEN_NOW_PUBLIC) null else it.customCa,
            )
        }
    }

    /** The fingerprint this device remembers for [server], if it is one only this device vouches for. */
    fun rememberedCertificate(server: String): String? = storage.loadCert(server)

    fun dismissCertificateChange() {
        _uiState.update { it.copy(certificateChange = null) }
    }

    fun register(username: String, password: String) {
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Username and password cannot be empty") }
            return
        }
        PasswordPolicy.problem(password, cleanUsername)?.let { weak ->
            _uiState.update { it.copy(errorMessage = weak) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val registered = auth.register(
                        server = _uiState.value.serverUrl,
                        username = cleanUsername,
                        password = password,
                    )
                    persisting(registered.session)
                    rememberPassword(registered.session.state, password)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            enrolledDevice = registered.session.state,
                            currentSession = registered.session,
                            recoveryPhrase = registered.phrase,
                            isNewAccount = true
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = t.message ?: "Registration failed", certificateChange = t.certificateChange())
                }
            }
        }
    }

    fun login(password: String) {
        val device = _uiState.value.enrolledDevice ?: run {
            _uiState.update { it.copy(errorMessage = "No enrolled device found") }
            return
        }

        if (password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Password cannot be empty") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                showSession(unlock(device, password), password)
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = t.message ?: "Authentication failed", certificateChange = t.certificateChange())
                }
            }
        }
    }

    /** Shows [session], and signs in behind it when it opened from the vault copy. */
    private fun showSession(session: Session, password: String) {
        if (SignedOutDevice.matches(session.state.deviceId)) {
            // Signed out while the server was answering, so the session is not wanted.
            _uiState.update { it.copy(isLoading = false) }
            if (!session.offline) revoke(session)
            return
        }
        // Before this one touches the vault or the uploads, which the two would share.
        Sessions.closed.end()
        _uiState.update { it.copy(isLoading = false, currentSession = session, offlineNotice = null) }
        if (session.offline) connectBehind(session, password)
    }

    fun startPairJoin(username: String) {
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Username cannot be empty") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = _uiState.value.serverUrl
                    // Core signs the enrollment and starts this device's half of
                    // the pairing's CPace run, whose password is the code's last
                    // five words. Only the first three reach the server.
                    val joined = auth.startPairing(server, cleanUsername)

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            pairState = PairState(
                                pairCode = joined.code,
                                qrText = joined.qrText,
                                username = cleanUsername,
                                isReady = false,
                                joining = joined,
                            )
                        )
                    }

                    pollPairStatus(server, joined)
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = t.message ?: "Pairing request failed", certificateChange = t.certificateChange())
                }
            }
        }
    }

    private fun pollPairStatus(server: String, joining: JoinPairing) {
        viewModelScope.launch {
            try {
                while (true) {
                    val next = withContext(Dispatchers.IO) {
                        pairJoinStep(api, server, joining, "Android on ${DeviceLabels.platform()}")
                    }
                    when (next) {
                        is PairJoinStep.Ready -> {
                            _uiState.update {
                                it.copy(pairState = it.pairState?.copy(isReady = true, pin = next.pin))
                            }
                            break
                        }
                        PairJoinStep.Expired -> {
                            _uiState.update {
                                it.copy(
                                    errorMessage = "That pairing code expired or was turned down. Start again.",
                                    pairState = null,
                                )
                            }
                            break
                        }
                        is PairJoinStep.Wait -> delay(next.afterMs)
                    }
                }
            } catch (t: Throwable) {
                // Only core refuses here, and a refusal ends the pairing: the
                // approving device's answer did not verify.
                _uiState.update {
                    it.copy(errorMessage = t.message ?: "Pairing failed", pairState = null)
                }
            }
        }
    }

    fun finishPairLogin(password: String) {
        val pairState = _uiState.value.pairState ?: return
        val pendingDevice = pairState.joining?.device ?: return
        val pin = pairState.pin ?: return
        val username = pairState.username.ifBlank { _uiState.value.enrolledDevice?.username ?: "" }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = _uiState.value.serverUrl
                    val devState = DeviceState(
                        server = server,
                        username = username,
                        accountId = UNKNOWN_ID,
                        collectionId = UNKNOWN_ID,
                        deviceId = pendingDevice.device.deviceId,
                        hpkeSk = pendingDevice.hpkeSk,
                        mldsaSeed = pendingDevice.mldsaSeed,
                        ed25519Sk = pendingDevice.ed25519Sk,
                        rosterSeq = pin.rosterSeq,
                        rosterTranscript = pin.transcript,
                        // The approver vouches for the manifest sequence it holds, which
                        // becomes this device's own high-water mark.
                        manifestSeq = pin.manifestSeq,
                    )

                    val session = persisting(auth.login(devState, password))
                    rememberPassword(session.state, password)

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            enrolledDevice = session.state,
                            currentSession = session,
                            pairState = null
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = t.message ?: "Pairing sign-in failed", certificateChange = t.certificateChange())
                }
            }
        }
    }

    private val phraseGate = PhraseGate()

    fun phraseConfirmed() = phraseGate.confirmed()

    /** The check was closed without passing it, so the recovery sends nothing. */
    fun phraseAbandoned() = phraseGate.abandoned()

    fun recover(username: String, phrase: String, password: String) {
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank() || phrase.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please fill in all fields") }
            return
        }
        PasswordPolicy.problem(password, cleanUsername)?.let { weak ->
            _uiState.update { it.copy(errorMessage = weak) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val recovered = auth.recover(
                        server = _uiState.value.serverUrl,
                        username = cleanUsername,
                        phrase = phrase,
                        password = password,
                        confirmPhrase = { replacement ->
                            phraseGate.await({ shown -> _uiState.update { it.copy(phraseToConfirm = shown) } }, replacement)
                        },
                    )
                    persisting(recovered.session)
                    rememberPassword(recovered.session.state, password)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            enrolledDevice = recovered.session.state,
                            currentSession = recovered.session,
                            // Recovery rotates the vault key, so the phrase just used
                            // no longer works. The phrase screen shows this one.
                            recoveryPhrase = recovered.phrase
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = t.message ?: "Recovery failed", certificateChange = t.certificateChange())
                }
            }
        }
    }

    /**
     * Locks the vault, and ends the session on the server.
     *
     * The local session goes first: a lock has to take effect whether or not
     * the server can be reached, and a token left behind is far less of a
     * problem than a vault that stays open because a request timed out.
     */
    fun welcomeFinished() {
        _uiState.update { it.copy(isNewAccount = false) }
    }

    /** The user has said the words are stored, so they are not kept here. */
    fun phraseStored() {
        _uiState.update { it.copy(recoveryPhrase = null) }
    }

    fun lock() = lock(revokeAfter = null)

    /** The session is ended on the server once [revokeAfter] is done with it. */
    private fun lock(revokeAfter: Job?) {
        val active = _uiState.value.currentSession
        reconnectPassword = null
        if (pendingBiometricPassword != null) cancelBiometricEnrollment()
        // Left to finish, so that the session it opens at the server can be ended.
        connectJob = null
        retryJob?.cancel()
        retryJob = null
        _uiState.update { it.copy(currentSession = null, recoveryPhrase = null, queuedChanges = queuedChanges()) }
        SecretClipboard.clearIfHeld(getApplication())
        Sessions.close(active, revokeAfter)
    }

    /**
     * Locks, then forgets this device's keys.
     *
     * Nothing is deleted from the account: getting back in means pairing from
     * another signed-in device or using the recovery phrase.
     */
    fun signOut() {
        // What unfinished uploads hold at the server is given back while the session can still ask.
        lock(revokeAfter = com.sealbook.app.data.drive.DriveTransfers.cancelAll())
        resetDevice()
    }

    fun persistPasswordChange(state: DeviceState) {
        Sessions.close(_uiState.value.currentSession)
        storage.save(state)
        // The old password must stop opening the vault copy. The next unlock
        // signs in with the server and seals a check of the new one.
        storage.clearPasswordCheck()
        // The sealed password is now the old one, and nothing on the device can tell
        // that apart from a wrong password, so the enrollment goes rather than rot.
        biometrics.clear()
        pendingBiometricPassword = null
        _uiState.update {
            it.copy(
                enrolledDevice = state,
                currentSession = null,
                biometric = BiometricUnlockState(message = "Fingerprint unlock turned off by the password change.")
            )
        }
    }

    /**
     * Saves the state a rename returned. The password is unchanged, so the
     * fingerprint enrollment stays.
     */
    fun persistUsernameChange(state: DeviceState) {
        storage.save(state)
        _uiState.update { it.copy(enrolledDevice = state) }
    }

    fun resetDevice() {
        Sessions.closed.end()
        _uiState.value.enrolledDevice?.let { SignedOutDevice.mark(it.deviceId) }
        storage.clear()
        SealbookContactSources.signOut(getApplication())
        ReminderScheduler.clear(getApplication())
        ViewSelectionStore.clear()
        localCopy.signOut()
        localCopy = OfflineStore(getApplication())
        forgetDriveChunks()
        com.sealbook.app.data.drive.DriveTransfers.forgetSaved()
        reconnectPassword = null
        _uiState.update { it.copy(queuedChanges = 0) }
        AccountSettingsStore.reset()
        biometrics.clear()
        pendingBiometricPassword = null
        _uiState.update {
            it.copy(
                enrolledDevice = null,
                currentSession = null,
                recoveryPhrase = null,
                pairState = null,
                errorMessage = null,
                lockName = null,
                biometric = BiometricUnlockState()
            )
        }
    }

    // ---- Fingerprint unlock ----

    /**
     * Checks [password] against the server before anything is sealed under a
     * fingerprint, so enrolling cannot leave behind a credential that only fails
     * later. A sign-in does not disturb the session the caller is already using.
     */
    fun enrollBiometricUnlock(password: String) {
        val device = _uiState.value.enrolledDevice ?: return
        if (password.isBlank()) {
            _uiState.update { it.copy(biometric = it.biometric.copy(message = "Enter your password.", isError = true)) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(biometric = it.biometric.copy(isBusy = true, message = null, isError = false)) }
            try {
                withContext(Dispatchers.IO) { storage.save(auth.checkPassword(device, password)) }
                if (SignedOutDevice.matches(device.deviceId)) return@launch
                if (_uiState.value.currentSession == null) {
                    // Locked while the server was checking it.
                    cancelBiometricEnrollment()
                    return@launch
                }
                pendingBiometricPassword = password
                _uiState.update {
                    it.copy(biometric = it.biometric.copy(isBusy = false, awaitingPrompt = true))
                }
            } catch (t: Throwable) {
                pendingBiometricPassword = null
                val message = if (t is ApiError && t.status == 401) {
                    "That password is not correct."
                } else {
                    t.message ?: "Could not verify your password"
                }
                _uiState.update {
                    it.copy(biometric = it.biometric.copy(isBusy = false, awaitingPrompt = false, message = message, isError = true))
                }
            }
        }
    }

    /** The cipher the fingerprint prompt has to authorize before [sealBiometricUnlock]. */
    fun biometricEnrollCipher(): Cipher? = runCatching { biometrics.encryptCipher() }.getOrNull()

    fun sealBiometricUnlock(cipher: Cipher) {
        val password = pendingBiometricPassword
        pendingBiometricPassword = null
        if (password == null) {
            _uiState.update { it.copy(biometric = it.biometric.copy(awaitingPrompt = false)) }
            return
        }
        val result = runCatching { biometrics.seal(cipher, password) }
        _uiState.update {
            it.copy(
                biometric = BiometricUnlockState(
                    isEnrolled = biometrics.isEnrolled,
                    message = if (result.isSuccess) {
                        "Fingerprint unlock is on for this device."
                    } else {
                        result.exceptionOrNull()?.message ?: "Could not store the fingerprint unlock"
                    },
                    isError = result.isFailure
                )
            )
        }
    }

    /** Abandons an enrollment, whether the user backed out or the prompt failed. */
    fun cancelBiometricEnrollment(message: String? = null) {
        pendingBiometricPassword = null
        _uiState.update {
            it.copy(biometric = it.biometric.copy(isBusy = false, awaitingPrompt = false, message = message, isError = message != null))
        }
    }

    fun disableBiometricUnlock() {
        biometrics.clear()
        pendingBiometricPassword = null
        _uiState.update {
            it.copy(
                biometric = BiometricUnlockState(
                    isEnrolled = biometrics.isEnrolled,
                    message = "Fingerprint unlock is off. Unlock with your password."
                )
            )
        }
    }

    fun clearBiometricMessage() {
        _uiState.update { it.copy(biometric = it.biometric.copy(message = null, isError = false)) }
    }

    /**
     * The cipher the fingerprint prompt has to authorize before [unlockWithBiometric],
     * or null once the platform has thrown the key away.
     */
    fun biometricUnlockCipher(): Cipher? {
        val cipher = biometrics.decryptCipher()
        if (cipher != null) return cipher
        _uiState.update {
            it.copy(
                biometric = it.biometric.copy(isEnrolled = biometrics.isEnrolled),
                errorMessage = if (biometrics.isEnrolled) {
                    "This device would not release the fingerprint key. Unlock with your password."
                } else {
                    "Fingerprint unlock was reset because the device's fingerprints changed. Unlock with your password."
                }
            )
        }
        return null
    }

    fun unlockWithBiometric(cipher: Cipher) {
        val password = biometrics.open(cipher)
        if (password == null) {
            _uiState.update { it.copy(errorMessage = "Could not read the stored password. Unlock with your password.") }
            return
        }
        loginWithStoredPassword(password)
    }

    fun reportBiometricUnlockFailure(message: String?) {
        if (message != null) _uiState.update { it.copy(errorMessage = message) }
    }

    /**
     * Sign-in with a password the fingerprint released. A 401 means the account
     * password has since been changed elsewhere, so the enrollment is dropped rather
     * than left to fail on every attempt; a transport failure leaves it alone.
     */
    private fun loginWithStoredPassword(password: String) {
        val device = _uiState.value.enrolledDevice ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                showSession(unlock(device, password), password)
            } catch (t: Throwable) {
                val stale = t is ApiError && t.status == 401
                if (stale) biometrics.clear()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        certificateChange = t.certificateChange(),
                        errorMessage = if (stale) {
                            "Your password has changed. Fingerprint unlock is off; unlock with your password."
                        } else {
                            t.message ?: "Authentication failed"
                        },
                        biometric = it.biometric.copy(isEnrolled = biometrics.isEnrolled)
                    )
                }
            }
        }
    }
}
