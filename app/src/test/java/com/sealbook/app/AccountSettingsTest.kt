package com.sealbook.app

import com.sealbook.app.data.model.*
import com.sealbook.app.data.settings.AccountSettingsSerialization
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountSettingsTest {

    @Test
    fun settingsRoundTrip() {
        val settings = AccountSettings(
            features = mapOf(
                FeatureKey.CONTACTS to true,
                FeatureKey.CALENDAR to false,
                FeatureKey.NOTES to true,
            ),
            contactMode = ContactMode.DETAILED,
            accent = AccentKey.PURPLE,
            displayName = "Ada",
        )
        val parsed = AccountSettingsSerialization.parse(
            AccountSettingsSerialization.serialize(settings)
        )

        assertTrue(parsed.isEnabled(FeatureKey.CONTACTS))
        assertFalse(parsed.isEnabled(FeatureKey.CALENDAR))
        assertEquals(ContactMode.DETAILED, parsed.contactMode)
        assertEquals(AccentKey.PURPLE, parsed.accent)
        assertEquals("Ada", parsed.displayName)
    }

    @Test
    fun changingAnotherSettingKeepsTheNameAndClearingItRemovesTheKey() {
        val named = AccountSettingsSerialization.serialize(AccountSettings(displayName = "Ada"))
        val toggled = AccountSettingsSerialization.withFeature(
            AccountSettingsSerialization.parse(named), FeatureKey.NOTES, false,
        )
        assertEquals("Ada", toggled.displayName)

        val cleared = AccountSettingsSerialization.serialize(toggled.copy(displayName = null), named)
        assertFalse(JSONObject(cleared).has("displayName"))
    }

    @Test
    fun aMissingFlagReadsAsEnabled() {
        val parsed = AccountSettingsSerialization.parse("""{"@type":"AccountSettings","features":{}}""")
        assertEquals(FeatureKey.entries.size, parsed.enabled.size)
    }

    @Test
    fun anAllOffPayloadIsRepairedRatherThanLeavingAnEmptyAccount() {
        val parsed = AccountSettingsSerialization.parse(
            """{"features":{"contacts":false,"calendar":false,"notes":false,"bookmarks":false,"tasks":false,"drive":false}}"""
        )
        assertEquals(listOf(FeatureKey.CONTACTS), parsed.enabled)
    }

    @Test
    fun anUnreadablePayloadReadsAsEverythingEnabled() {
        val parsed = AccountSettingsSerialization.parse("not json at all")
        assertEquals(FeatureKey.entries.size, parsed.enabled.size)
        assertEquals(ContactMode.BASIC, parsed.contactMode)
        assertEquals(DEFAULT_ACCENT, parsed.accent)
    }

    @Test
    fun anUnknownAccentOrModeFallsBackRatherThanFailing() {
        val parsed = AccountSettingsSerialization.parse("""{"accent":"chartreuse","contactMode":"wizard"}""")
        assertEquals(DEFAULT_ACCENT, parsed.accent)
        assertEquals(ContactMode.BASIC, parsed.contactMode)
    }

    @Test
    fun theLastEnabledFeatureCannotBeTurnedOff() {
        var settings = AccountSettings()
        settings = AccountSettingsSerialization.withFeature(settings, FeatureKey.CALENDAR, false)
        settings = AccountSettingsSerialization.withFeature(settings, FeatureKey.NOTES, false)
        settings = AccountSettingsSerialization.withFeature(settings, FeatureKey.BOOKMARKS, false)
        settings = AccountSettingsSerialization.withFeature(settings, FeatureKey.TASKS, false)
        settings = AccountSettingsSerialization.withFeature(settings, FeatureKey.DRIVE, false)
        assertEquals(listOf(FeatureKey.CONTACTS), settings.enabled)

        val unchanged = AccountSettingsSerialization.withFeature(settings, FeatureKey.CONTACTS, false)
        assertEquals("the rule is enforced here, not only in the UI", listOf(FeatureKey.CONTACTS), unchanged.enabled)
    }

    @Test
    fun aFieldWrittenByANewerClientSurvivesAnEditHere() {
        val previous = """{"@type":"AccountSettings","version":"1.0","accent":"rose","density":"compact"}"""
        val out = JSONObject(
            AccountSettingsSerialization.serialize(AccountSettings(accent = AccentKey.GREEN), previous)
        )

        assertEquals("green", out.getString("accent"))
        assertEquals("compact", out.getString("density"))
    }

    @Test
    fun theWebClientsPayloadParsesHere() {
        val raw = """{"@type":"AccountSettings","version":"1.0",""" +
            """"features":{"contacts":true,"calendar":true,"notes":false},""" +
            """"contactMode":"detailed","accent":"cyan"}"""
        val parsed = AccountSettingsSerialization.parse(raw)

        assertFalse(parsed.isEnabled(FeatureKey.NOTES))
        assertTrue(parsed.isDetailedContacts)
        assertEquals(AccentKey.CYAN, parsed.accent)
    }

    @Test
    fun theWellKnownIdsMatchTheProtocolCrate() {
        assertEquals("00000000-0000-0000-0000-000000000004", ACCOUNT_SETTINGS_ID)
        assertEquals("00000000-0000-0000-0000-000000000003", LEGACY_ACCOUNT_SETTINGS_ID)
        assertEquals("00000000-0000-0000-0000-000000000002", DEFAULT_NOTEBOOK_ID)
    }

    @Test
    fun accentColoursMatchTheWebPalette() {
        assertEquals(0xFF7AA2F7, AccentKey.BLUE.base)
        assertEquals(0xFF5A7FCF, AccentKey.BLUE.dim)
        assertEquals(0xFFBB9AF7, AccentKey.PURPLE.base)
    }
}
