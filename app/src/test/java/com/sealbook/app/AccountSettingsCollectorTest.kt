package com.sealbook.app

import uniffi.sealbook_core.CorePayloadKind
import com.sealbook.app.data.model.*
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.settings.AccountSettingsStore
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/**
 * Two objects can answer to the settings shape until a legacy account's copy at
 * the calendar's id is migrated, so which one wins is not incidental.
 */
class AccountSettingsCollectorTest {

    @After
    fun reset() {
        AccountSettingsStore.reset()
    }

    private val canonical = """{"@type":"AccountSettings","version":"1.0","accent":"green"}"""
    private val legacy = """{"@type":"AccountSettings","version":"1.0","accent":"rose"}"""

    @Test
    fun theCanonicalIdWinsWhicheverOrderTheServerServedThem() {
        val first = AccountSettingsCollector()
        assertTrue(first.offer(LEGACY_ACCOUNT_SETTINGS_ID, CorePayloadKind.ACCOUNT_SETTINGS, legacy))
        assertTrue(first.offer(ACCOUNT_SETTINGS_ID, CorePayloadKind.ACCOUNT_SETTINGS, canonical))
        first.publish()
        assertEquals(AccentKey.GREEN, AccountSettingsStore.settings.value.accent)
        assertFalse(AccountSettingsStore.storedUnderLegacyId)

        val second = AccountSettingsCollector()
        second.offer(ACCOUNT_SETTINGS_ID, CorePayloadKind.ACCOUNT_SETTINGS, canonical)
        second.offer(LEGACY_ACCOUNT_SETTINGS_ID, CorePayloadKind.ACCOUNT_SETTINGS, legacy)
        second.publish()
        assertEquals(AccentKey.GREEN, AccountSettingsStore.settings.value.accent)
    }

    @Test
    fun settingsFoundOnlyUnderTheOldIdAreFlaggedForMigration() {
        val collector = AccountSettingsCollector()
        collector.offer(LEGACY_ACCOUNT_SETTINGS_ID, CorePayloadKind.ACCOUNT_SETTINGS, legacy)
        collector.publish()

        assertEquals(AccentKey.ROSE, AccountSettingsStore.settings.value.accent)
        assertTrue(
            "the default calendar would otherwise overwrite them",
            AccountSettingsStore.storedUnderLegacyId,
        )
    }

    @Test
    fun aPayloadIsRecognisedByItsTypeWhenTheContentTypeIsUnknown() {
        val collector = AccountSettingsCollector()
        assertTrue(collector.offer("any-id", CorePayloadKind.ACCOUNT_SETTINGS, canonical))
    }

    @Test
    fun anythingElseIsLeftForTheScreenToDispatch() {
        val collector = AccountSettingsCollector()
        assertFalse(collector.offer("obj-1", CorePayloadKind.NOTE, """{"@type":"Note"}"""))
        assertFalse(collector.offer("obj-2", CorePayloadKind.CONTACT, """{"@type":"Card"}"""))
    }

    @Test
    fun anAccountWithNoSettingsObjectReadsAsTheDefaults() {
        AccountSettingsCollector().publish()

        assertEquals(DEFAULT_ACCENT, AccountSettingsStore.settings.value.accent)
        assertEquals(FeatureKey.entries.size, AccountSettingsStore.settings.value.enabled.size)
        assertNull("nothing to merge onto", AccountSettingsStore.raw)
    }

    @Test
    fun theRawPayloadIsKeptSoASaveMergesOntoIt() {
        val collector = AccountSettingsCollector()
        collector.offer(ACCOUNT_SETTINGS_ID, CorePayloadKind.ACCOUNT_SETTINGS, canonical)
        collector.publish()

        assertEquals(canonical, AccountSettingsStore.raw)
    }
}
