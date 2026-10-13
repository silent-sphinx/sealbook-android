package com.sealbook.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.api.signedManifestJson
import uniffi.sealbook_android.pairConfirmationCode
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.data.storage.BiometricUnlockStore
import com.sealbook.app.data.storage.DeviceStorage
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.storage.VaultSnapshotStore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_android.*
import javax.crypto.Cipher

data class PairState(
    val pairId: String,
    val confirm: String,
    val username: String = "",
    val isReady: Boolean = false,
    val pendingDevice: DeviceResult? = null,
    /**
     * The roster the account was on when this pairing started, which the
     * confirmation code commits to and this device anchors on.
     */
    val rosterSeq: ULong = 0uL,
    val rosterTranscript: String = "",
)

data class AuthUiState(
    val serverUrl: String = "",
    val enrolledDevice: DeviceState? = null,
    val currentSession: Session? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val recoveryPhrase: String? = null,
    val pairState: PairState? = null,
    val serverCheck: ServerCheckState = ServerCheckState(),
    val biometric: BiometricUnlockState = BiometricUnlockState(),
    /** Set when the session was opened from the offline snapshot. */
    val offlineNotice: String? = null,
    /**
     * Set by registration and cleared when the welcome is finished, so a new
     * account is set up once. Recovery reaches the same phrase screen but never
     * sets it: a recovered account has already been set up.
     */
    val isNewAccount: Boolean = false,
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

private fun networkErrorMessage(error: Throwable): String {
    val chain = generateSequence(error) { it.cause }.toList()
    val detail = chain.firstOrNull { !it.message.isNullOrBlank() }?.message
    val type = chain.firstOrNull()?.javaClass?.simpleName ?: "Error"
    return "$type${if (detail.isNullOrBlank()) "" else ": $detail"}"
}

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
        // Every successful read leaves a copy behind, which is what the vault
        // opens from when the server cannot be reached.
        snapshotSink = { objects -> snapshots.save(objects) }
        snapshotSource = { snapshots.load() }
        storage.save(state)
    }

    /**
     * A read-only session over the last successful read.
     *
     * No token and no collection key: the snapshot holds plaintext, so the vault
     * is readable, and every write is refused rather than queued.
     */
    private fun offlineSession(device: DeviceState): Session? {
        if (!snapshots.exists) return null
        return Session(state = device, collectionKey = "", token = "").apply {
            offline = true
            persistState = { storage.save(it) }
            snapshotSource = { snapshots.load() }
        }
    }

    /**
     * Opens a session, falling back to the offline snapshot when the server
     * cannot be reached.
     *
     * Only a transport failure takes the offline path: a refused password or a
     * revoked device is an answer from the server, and showing the vault anyway
     * would turn a rejection into a successful unlock.
     */
    private suspend fun openSessionOrOffline(device: DeviceState, password: String): Session =
        try {
            withContext(Dispatchers.IO) { persisting(auth.login(device, password)) }
        } catch (io: IOException) {
            offlineSession(device) ?: throw io
        }
    private val snapshots = VaultSnapshotStore(application)
    private val biometrics = BiometricUnlockStore(application)
    private val api = SealbookApi()
    private val auth = AuthClient(api)
    private val storedDevice = storage.load()

    /** Held only between a verified password and the fingerprint that seals it. */
    private var pendingBiometricPassword: String? = null

    private val _uiState = MutableStateFlow(
        AuthUiState(
            serverUrl = storedDevice?.server ?: "",
            enrolledDevice = storedDevice,
            biometric = BiometricUnlockState(isEnrolled = biometrics.isEnrolled)
        )
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun updateServerUrl(url: String) {
        val normalized = url.trim().removeSuffix("/")
        _uiState.update { state ->
            state.enrolledDevice?.let { device ->
                val updatedDevice = device.copy(server = normalized)
                storage.save(updatedDevice)
                state.copy(serverUrl = normalized, enrolledDevice = updatedDevice)
            } ?: state.copy(serverUrl = normalized)
        }
    }

    fun checkAndSaveServerUrl(url: String) {
        val normalized = url.trim().removeSuffix("/")
        val parsed = runCatching { Uri.parse(normalized) }.getOrNull()
        if (normalized.isBlank() || parsed?.scheme !in setOf("http", "https") || parsed?.host.isNullOrBlank()) {
            _uiState.update { it.copy(serverCheck = ServerCheckState(message = "Enter a valid http or https URL.")) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(serverCheck = ServerCheckState(isChecking = true)) }
            try {
                api.checkHealth(normalized)
                updateServerUrl(normalized)
                _uiState.update {
                    it.copy(serverCheck = ServerCheckState(isReachable = true, message = "Connection verified."))
                }
            } catch (t: Throwable) {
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

    fun register(username: String, password: String) {
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Username and password cannot be empty") }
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
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Registration failed") }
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
                val session = openSessionOrOffline(device, password)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        currentSession = session,
                        offlineNotice = if (session.offline) {
                            "The server could not be reached, so the vault is open for reading only."
                        } else {
                            null
                        },
                    )
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Authentication failed") }
            }
        }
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
                    val newDevice = createDevice()

                    val joinBody = JSONObject().apply {
                        put("username", cleanUsername)
                        put("device", JSONObject().apply {
                            put("device_id", newDevice.deviceId)
                            put("mldsa_pk", newDevice.mldsaPk)
                            put("ed25519_pk", newDevice.ed25519Pk)
                            put("xwing_hpke_pk", newDevice.hpkePk)
                        })
                        put("enrollment_signature", JSONObject().apply {
                            put("mldsa", newDevice.enrollmentMldsa)
                            put("ed25519", newDevice.enrollmentEd25519)
                        })
                    }

                    val joined = api.pairJoin(server, joinBody)
                    val pairId = joined.getString("pair_id")
                    val pairCode = joined.getString("pair_code")
                    val rosterSeq = joined.optLong("roster_seq", 0L).toULong()
                    val rosterTranscript = joined.optString("roster_transcript", "")
                    if (rosterSeq == 0uL || rosterTranscript.isBlank()) {
                        throw IllegalStateException(
                            "The server sent no device roster for this account to anchor on."
                        )
                    }
                    // The code covers the roster this device is told the account is
                    // on, so comparing the two codes also confirms the approver's view
                    // of the device list. That anchor becomes this device's pin, so its
                    // first roster fetch is checked against something the user vouched
                    // for rather than against a MAC keyed from a collection key the
                    // same server supplies.
                    val confirm = pairConfirmationCode(
                        pairId = pairId,
                        deviceId = newDevice.deviceId,
                        mldsaPkB64 = newDevice.mldsaPk,
                        ed25519PkB64 = newDevice.ed25519Pk,
                        hpkePkB64 = newDevice.hpkePk,
                        rosterSeq = rosterSeq,
                        rosterTranscriptB64 = rosterTranscript,
                    )
                    if (joined.getString("confirm") != confirm) {
                        throw IllegalStateException("Pairing confirmation mismatch")
                    }

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            pairState = PairState(
                                pairId = pairCode,
                                confirm = confirm,
                                username = username,
                                isReady = false,
                                pendingDevice = newDevice,
                                rosterSeq = rosterSeq,
                                rosterTranscript = rosterTranscript,
                            )
                        )
                    }

                    pollPairStatus(server, pairCode)
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Pairing request failed") }
            }
        }
    }

    private fun pollPairStatus(server: String, pairId: String) {
        viewModelScope.launch {
            while (true) {
                delay(2000)
                try {
                    val status = withContext(Dispatchers.IO) {
                        api.pairStatus(server, pairId)
                    }
                    val st = status.optString("status", "")
                    if (st == "ready") {
                        _uiState.update {
                            it.copy(pairState = it.pairState?.copy(isReady = true))
                        }
                        break
                    } else if (st == "expired") {
                        _uiState.update {
                            it.copy(errorMessage = "Pairing code expired", pairState = null)
                        }
                        break
                    }
                } catch (_: Exception) {
                    // Continue polling
                }
            }
        }
    }

    fun finishPairLogin(password: String) {
        val pairState = _uiState.value.pairState ?: return
        val pendingDevice = pairState.pendingDevice ?: return
        val username = pairState.username.ifBlank { _uiState.value.enrolledDevice?.username ?: "" }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = _uiState.value.serverUrl
                    val devState = DeviceState(
                        server = server,
                        username = username,
                        accountId = "",
                        collectionId = "",
                        deviceId = pendingDevice.deviceId,
                        kdfSalt = "",
                        hpkeSk = pendingDevice.hpkeSk,
                        mldsaSeed = pendingDevice.mldsaSeed,
                        ed25519Sk = pendingDevice.ed25519Sk,
                        rosterSeq = pairState.rosterSeq,
                        rosterTranscript = pairState.rosterTranscript,
                    )

                    val session = persisting(auth.login(devState, password))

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
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Pairing sign-in failed") }
            }
        }
    }

    fun recover(username: String, phrase: String, password: String) {
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank() || phrase.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please fill in all fields") }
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
                    )
                    persisting(recovered.session)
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
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Recovery failed") }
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

    fun lock() {
        val active = _uiState.value.currentSession
        _uiState.update { it.copy(currentSession = null) }
        // The shared vault cache belongs to this session; the next one reads fresh.
        active?.let { VaultStore.release(it) }
        AccountSettingsStore.reset()
        // An offline session holds no token, so there is nothing to revoke.
        if (active != null && !active.offline) {
            viewModelScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        api.revokeSession(active.state.server, active.token)
                    }
                } catch (_: Throwable) {
                    // The local lock already protects the vault.
                }
            }
        }
    }

    /**
     * Locks, then forgets this device's keys.
     *
     * Nothing is deleted from the account: getting back in means pairing from
     * another signed-in device or using the recovery phrase.
     */
    fun signOut() {
        lock()
        resetDevice()
    }

    fun persistPasswordChange(state: DeviceState) {
        _uiState.value.currentSession?.let { VaultStore.release(it) }
        storage.save(state)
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

    fun resetDevice() {
        storage.clear()
        snapshots.clear()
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
                withContext(Dispatchers.IO) { persisting(auth.login(device, password)) }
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
                val session = openSessionOrOffline(device, password)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        currentSession = session,
                        offlineNotice = if (session.offline) {
                            "The server could not be reached, so the vault is open for reading only."
                        } else {
                            null
                        },
                    )
                }
            } catch (t: Throwable) {
                val stale = t is ApiError && t.status == 401
                if (stale) biometrics.clear()
                _uiState.update {
                    it.copy(
                        isLoading = false,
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
