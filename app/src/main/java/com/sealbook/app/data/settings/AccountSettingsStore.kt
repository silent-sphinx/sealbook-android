package com.sealbook.app.data.settings

import com.sealbook.app.data.model.AccountSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The account settings object as the whole app sees it.
 *
 * Shared rather than per screen: the tab bar, the contact form and the settings
 * screen all read the same flags, and every screen's vault read already passes
 * the settings object on its way past. One flow means a change made on one
 * screen is visible on the next without another round trip.
 *
 * [raw] is kept beside the parsed value so a write merges onto the stored
 * payload rather than onto nothing, which is what carries a field a newer
 * client wrote through an edit here.
 */
object AccountSettingsStore {

    private val _settings = MutableStateFlow(AccountSettings())
    val settings: StateFlow<AccountSettings> = _settings.asStateFlow()

    @Volatile
    var raw: String? = null
        private set

    /** Set when the account's settings were found under the pre-migration id. */
    @Volatile
    var storedUnderLegacyId: Boolean = false
        private set

    fun adopt(settings: AccountSettings, raw: String?, legacy: Boolean = false) {
        this.raw = raw
        storedUnderLegacyId = legacy
        _settings.value = settings
    }

    fun update(settings: AccountSettings) {
        _settings.value = settings
    }

    /** Called when a session ends, so the next account does not inherit these. */
    fun reset() {
        raw = null
        storedUnderLegacyId = false
        _settings.value = AccountSettings()
    }
}
