package com.sealbook.app.data.settings

import com.sealbook.app.data.model.ACCOUNT_SETTINGS_CONTENT_TYPE
import com.sealbook.app.data.model.ACCOUNT_SETTINGS_ID
import com.sealbook.app.data.model.AccountSettings
import com.sealbook.app.data.model.LEGACY_ACCOUNT_SETTINGS_ID

/**
 * Picks the account settings object out of a vault read.
 *
 * Every screen's read walks the whole collection, so each can hand the settings
 * object over on its way past instead of a second round trip. Two objects can
 * answer to this shape until a legacy account's copy at the calendar's id is
 * migrated, so the canonical id wins rather than whichever the server returned
 * last.
 */
class AccountSettingsCollector {

    private var foundId: String? = null
    private var settings = AccountSettings()
    private var raw: String? = null

    /** True when the row was the settings object and needs no further dispatch. */
    fun offer(objectId: String, contentType: String, payloadType: String?, payload: String): Boolean {
        if (contentType != ACCOUNT_SETTINGS_CONTENT_TYPE && payloadType != "AccountSettings") {
            return false
        }
        if (objectId == ACCOUNT_SETTINGS_ID || foundId != ACCOUNT_SETTINGS_ID) {
            settings = AccountSettingsSerialization.parse(payload)
            raw = payload
            foundId = objectId
        }
        return true
    }

    /** Makes what was read the settings the rest of the app sees. */
    fun publish() {
        AccountSettingsStore.adopt(
            settings = settings,
            raw = raw,
            legacy = foundId == LEGACY_ACCOUNT_SETTINGS_ID,
        )
    }
}
