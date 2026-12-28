package com.sealbook.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.PhraseGate
import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.api.rosterDevices
import com.sealbook.app.data.api.syncRoster
import com.sealbook.app.data.devices.DeviceLabels
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.export.AccountExport
import com.sealbook.app.data.model.*
import com.sealbook.app.data.settings.AccountSettingsSerialization
import com.sealbook.app.data.settings.AccountSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.sealbook_core.CoreDeviceEntry
import uniffi.sealbook_core.normalizeDisplayName
import uniffi.sealbook_core.normalizeUsername

data class AccountSettingsUiState(
    val saving: Boolean = false,
    val exporting: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    /** The finished export, waiting for the file picker to say where it goes. */
    val pendingExport: AccountExport.ExportData? = null,
    val renaming: Boolean = false,
    val renameError: String? = null,
    /** The renamed device state, to save before signing in again under the new name. */
    val renamedDevice: DeviceState? = null,
    val deleting: Boolean = false,
    val deleteError: String? = null,
    val accountDeleted: Boolean = false,
    /** A picked export file, parsed and waiting for the user to start the restore. */
    val pickedRestore: AccountExport.Restore? = null,
    val restoring: Boolean = false,
    val restoreProgress: Pair<Int, Int>? = null,
    val restoreError: String? = null,
    val restoreResult: String? = null,
    /** The roster's devices with their names, this one first, or null until they load. */
    val devices: List<CoreDeviceEntry>? = null,
    val devicesError: String? = null,
    /** True when the device list could not be read for want of a connection. */
    val devicesOffline: Boolean = false,
    /** The device a rename is being saved for. */
    val renamingDevice: String? = null,
    /** The device a revoke is running for, or "" while only the phrase is being replaced. */
    val rotatingFor: String? = null,
    val rotationProgress: Pair<Int, Int>? = null,
    val rotationError: String? = null,
    val rotationNotice: String? = null,
    /** The phrase the last rotation issued, shown until the user leaves the page. */
    val newPhrase: String? = null,
    /** The replacement phrase waiting for the user to pass the check, before anything is sent. */
    val phraseToConfirm: String? = null,
)

/**
 * Reads and writes the one sealed object the account's preferences live in.
 *
 * Separate from the three screen view models because the settings are not any
 * one screen's: the accent tints the whole app, and the feature flags decide
 * which screens exist at all.
 */
class AccountSettingsViewModel(val session: Session) : ViewModel() {
    private val api = SealbookApi()
    private val vault = VaultClient(api, session)
    // The session carries the posture pin, so a re-auth for an account change
    // checks it too, not just the first sign-in.
    private val auth = AuthClient(
        api,
        loadPosture = { session.loadServerPosture?.invoke(it) },
        savePosture = { server, posture -> session.saveServerPosture?.invoke(server, posture) },
        loadCert = { session.loadServerCert?.invoke(it) },
        saveCert = { server, fp -> session.saveServerCert?.invoke(server, fp) },
        forgetCert = { session.forgetServerCert?.invoke(it) },
        hasChosenCa = { session.hasChosenCa?.invoke(it) ?: false },
    )

    private val phraseGate = PhraseGate()

    private val _uiState = MutableStateFlow(AccountSettingsUiState())
    val uiState: StateFlow<AccountSettingsUiState> = _uiState.asStateFlow()

    private val vaultRepo = VaultStore.of(session)
    /** The verified roster's device ids, once fetched. Labels come from the shared vault. */
    private var roster: List<String>? = null

    init {
        viewModelScope.launch {
            vaultRepo.state.map { it.objects }.distinctUntilChanged().collect { objects ->
                roster?.let { publishDevices(it, objects) }
            }
        }
    }

    private fun publishDevices(ids: List<String>, objects: List<VaultObject>) {
        _uiState.update { it.copy(devices = DeviceLabels.entries(session, ids, objects), devicesError = null, devicesOffline = false) }
    }

    val settings: StateFlow<AccountSettings> = AccountSettingsStore.settings

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    fun setAccent(accent: AccentKey) = write(settings.value.copy(accent = accent))

    fun setContactMode(mode: ContactMode) = write(settings.value.copy(contactMode = mode))

    /** A blank [name] clears it. [onSaved] runs once it is written, or at once if nothing changed. */
    fun setDisplayName(name: String, onSaved: () -> Unit) {
        val next = settings.value.copy(displayName = normalizeDisplayName(name))
        if (next == settings.value) onSaved() else write(next, onSaved)
    }

    fun setFeature(feature: FeatureKey, enabled: Boolean) {
        val next = AccountSettingsSerialization.withFeature(settings.value, feature, enabled)
        if (next == settings.value) {
            _uiState.update {
                it.copy(errorMessage = "At least one section has to stay switched on.")
            }
            return
        }
        write(next)
    }

    /**
     * Writes the settings, showing them immediately.
     *
     * The local value is adopted before the write rather than after it: the
     * accent is the whole app's chrome, and waiting for a round trip to repaint
     * makes a tap on a swatch feel broken.
     */
    private fun write(next: AccountSettings, onSaved: () -> Unit = {}) {
        val previous = settings.value
        AccountSettingsStore.update(next)
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true, errorMessage = null) }
            try {
                val raw = AccountSettingsStore.raw
                val plaintext = withContext(Dispatchers.IO) {
                    AccountSettingsSerialization.serialize(next, raw).also { payload ->
                        VaultStore.of(session).put(
                            // Always the canonical id, which is what migrates an
                            // account whose settings were sealed under the id
                            // the default calendar now holds.
                            objectId = ACCOUNT_SETTINGS_ID,
                            contentType = ACCOUNT_SETTINGS_CONTENT_TYPE,
                            plaintext = payload,
                        )
                    }
                }
                AccountSettingsStore.adopt(next, plaintext)
                _uiState.update { it.copy(saving = false) }
                onSaved()
            } catch (t: Throwable) {
                // Put the old value back: a preference shown as changed but not
                // written is the one state the user cannot recover from.
                AccountSettingsStore.update(previous)
                _uiState.update {
                    it.copy(saving = false, errorMessage = t.message ?: "Failed to save settings")
                }
            }
        }
    }

    /**
     * Builds a full account export.
     *
     * Everything in the vault, not just what this client parses: a backup has to
     * carry an object a newer client wrote rather than quietly leaving it out.
     */
    fun buildAccountExport() {
        viewModelScope.launch {
            _uiState.update { it.copy(exporting = true, errorMessage = null) }
            try {
                val data = withContext(Dispatchers.IO) {
                    AccountExport.generate(session.state, vault.readAll())
                }
                _uiState.update { it.copy(exporting = false, pendingExport = data) }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(exporting = false, errorMessage = t.message ?: "Failed to build the export")
                }
            }
        }
    }

    fun exportSaved(written: Boolean) {
        _uiState.update {
            it.copy(
                pendingExport = null,
                successMessage = if (written) "Account exported" else null,
            )
        }
    }

    fun exportFailed(message: String) {
        _uiState.update { it.copy(pendingExport = null, errorMessage = message) }
    }

    /** Whether [newUsername] is worth asking the password for. Says why when it is not. */
    fun canRenameTo(newUsername: String): Boolean {
        val same = normalizeUsername(newUsername) == session.state.username
        _uiState.update { it.copy(renameError = if (same) "That is already the account name." else null) }
        return !same
    }

    fun changeUsername(newUsername: String, password: String) {
        val target = normalizeUsername(newUsername)
        viewModelScope.launch {
            _uiState.update { it.copy(renaming = true, renameError = null) }
            try {
                val state = withContext(Dispatchers.IO) { auth.changeUsername(session, target, password) }
                _uiState.update { it.copy(renaming = false, renamedDevice = state) }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(renaming = false, renameError = t.message ?: "Failed to change the account name")
                }
            }
        }
    }

    fun deleteAccount(password: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(deleting = true, deleteError = null) }
            try {
                withContext(Dispatchers.IO) { auth.deleteAccount(session, password) }
                _uiState.update { it.copy(deleting = false, accountDeleted = true) }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(deleting = false, deleteError = t.message ?: "Failed to delete the account")
                }
            }
        }
    }

    /** Parsed on pick, so a file that cannot be restored says so before anything is written. */
    fun pickRestore(document: String) {
        try {
            val restore = AccountExport.parse(document)
            _uiState.update { it.copy(pickedRestore = restore, restoreError = null, restoreResult = null) }
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(pickedRestore = null, restoreError = "That file cannot be imported: ${t.message}")
            }
        }
    }

    fun restoreFailed(message: String) {
        _uiState.update { it.copy(pickedRestore = null, restoreError = message) }
    }

    fun clearRestore() {
        _uiState.update { it.copy(pickedRestore = null, restoreError = null, restoreResult = null) }
    }

    /**
     * Writes the picked file's objects under the ids they carry. An object the
     * vault already holds is left alone unless [overwrite], since it is the
     * current copy and the file's may be older.
     */
    fun runRestore(overwrite: Boolean) {
        val picked = _uiState.value.pickedRestore ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(restoring = true, restoreError = null, restoreResult = null) }
            try {
                val (written, skipped) = withContext(Dispatchers.IO) {
                    val live = vault.liveIds()
                    val writes = picked.objects.filter { overwrite || it.id !in live }
                    vault.putAll(writes) { done, total ->
                        _uiState.update { it.copy(restoreProgress = done to total) }
                    }
                    writes.size to picked.objects.size - writes.size
                }
                val items = if (written == 1) "item" else "items"
                val left = if (skipped == 0) "" else {
                    " $skipped already in this vault ${if (skipped == 1) "was" else "were"} left alone; " +
                        "turn on Replace to restore them too."
                }
                _uiState.update {
                    it.copy(
                        restoring = false,
                        restoreProgress = null,
                        pickedRestore = null,
                        restoreResult = "Imported $written $items.$left",
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        restoring = false,
                        restoreProgress = null,
                        restoreError = "Import failed: ${t.message ?: "the vault could not be written"}",
                    )
                }
            }
        }
    }

    fun loadDevices() {
        if (session.offline) {
            _uiState.update { it.copy(devicesOffline = true) }
            return
        }
        vaultRepo.start()
        viewModelScope.launch {
            try {
                val ids = withContext(Dispatchers.IO) {
                    rosterDevices(syncRoster(api, session)).map { it.deviceId }
                }
                roster = ids
                publishDevices(ids, vaultRepo.state.value.objects)
                removeStaleLabels(ids)
            } catch (t: Throwable) {
                val offline = t is ApiError && t.isUnreachable
                _uiState.update {
                    it.copy(
                        devicesError = if (offline) null else t.message ?: "Failed to load devices",
                        devicesOffline = offline,
                    )
                }
            }
        }
    }

    /** Tombstones labels whose device has left the roster. Best effort. */
    private suspend fun removeStaleLabels(ids: List<String>) {
        try {
            withContext(Dispatchers.IO) {
                for (id in DeviceLabels.stale(ids, vaultRepo.state.value.objects)) {
                    vaultRepo.put(id, DeviceLabels.CONTENT_TYPE, "", tombstone = true)
                }
            }
        } catch (_: Throwable) {
        }
    }

    /** Renames any device on the roster. An empty name restores its generated one. */
    fun renameDevice(deviceId: String, name: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(renamingDevice = deviceId, devicesError = null) }
            try {
                withContext(Dispatchers.IO) {
                    val label = DeviceLabels.rename(vaultRepo.state.value.objects, deviceId, name)
                    vaultRepo.put(label.objectId, DeviceLabels.CONTENT_TYPE, label.payload)
                }
                _uiState.update { it.copy(renamingDevice = null) }
                onDone()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(renamingDevice = null, devicesError = t.message ?: "The device could not be renamed")
                }
            }
        }
    }

    fun revokeDevices(deviceIds: List<String>, password: String) = rotate(
        revokeDeviceIds = deviceIds,
        password = password,
        notice = "Device revoked and the vault key rotated. Save the new recovery phrase below; " +
            "your previous one no longer works.",
    )

    /**
     * Replaces the key the account owes, optionally revoking every other device in
     * the same pass: the rotation is the one moment that costs nothing extra.
     */
    fun rotateOwed(password: String, revokeOthers: Boolean) {
        val others = if (revokeOthers) {
            _uiState.value.devices.orEmpty().filter { !it.isCurrent }.map { it.deviceId }
        } else {
            emptyList()
        }
        rotate(
            revokeDeviceIds = others,
            password = password,
            notice = "The vault key was replaced. Save the new recovery phrase below; your " +
                "previous one no longer works.",
        )
    }

    fun phraseConfirmed() = phraseGate.confirmed()

    /** The check was closed without passing it, so nothing is sent. */
    fun phraseAbandoned() = phraseGate.abandoned()

    override fun onCleared() {
        phraseGate.abandoned()
        super.onCleared()
    }

    fun rotatePhrase(password: String) = rotate(
        revokeDeviceIds = emptyList(),
        password = password,
        notice = "New recovery phrase generated and the vault key rotated. Your previous " +
            "recovery words no longer work.",
    )

    private fun rotate(revokeDeviceIds: List<String>, password: String, notice: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    rotatingFor = revokeDeviceIds.joinToString(","),
                    rotationProgress = null,
                    rotationError = null,
                    rotationNotice = null,
                )
            }
            try {
                val rotation = withContext(Dispatchers.IO) {
                    auth.rotateVault(
                        session,
                        revokeDeviceIds,
                        password,
                        confirmPhrase = { phrase ->
                            phraseGate.await({ shown -> _uiState.update { it.copy(phraseToConfirm = shown) } }, phrase)
                        },
                    ) { done, total ->
                        _uiState.update { it.copy(rotationProgress = done to total) }
                    }
                }
                _uiState.update {
                    it.copy(
                        rotatingFor = null,
                        rotationProgress = null,
                        newPhrase = rotation.phrase,
                        rotationNotice = if (rotation.upgraded > 0) {
                            "$notice ${rotation.upgraded} objects were moved to the current format."
                        } else {
                            notice
                        },
                    )
                }
                if (revokeDeviceIds.isNotEmpty()) loadDevices()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        rotatingFor = null,
                        rotationProgress = null,
                        rotationError = t.message ?: "The vault key could not be rotated",
                    )
                }
            }
        }
    }

    fun clearRotationMessages() {
        _uiState.update { it.copy(rotationError = null, rotationNotice = null) }
    }

    fun clearAccountErrors() {
        _uiState.update { it.copy(renameError = null, deleteError = null) }
    }
}

class AccountSettingsViewModelFactory(private val session: Session) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AccountSettingsViewModel::class.java)) {
            return AccountSettingsViewModel(session) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
