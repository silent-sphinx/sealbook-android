package com.sealbook.app

import com.sealbook.app.data.model.*
import com.sealbook.app.data.settings.AccountSettingsSerialization
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.sealbook_core.CoreAccountSettings
import uniffi.sealbook_core.CoreAccountSettingsDraft
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreFeatureFlag
import uniffi.sealbook_core.accountSettingsKeys
import uniffi.sealbook_core.canDisableFeature
import uniffi.sealbook_core.settingsParse
import uniffi.sealbook_core.settingsWithFeature
import uniffi.sealbook_core.settingsWrite

/**
 * The shared settings fixture, through the same core the CLI and the web client
 * run. Held to the same document as `sealbook-core/tests/settings.rs` and
 * `sealbook-web/src/lib/settingsParity.test.ts`.
 */
class SettingsPayloadTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/settings.json"))
    private val constants = fixture.getJSONObject("constants")

    private fun strings(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }

    private fun flagsOf(array: JSONArray?): List<CoreFeatureFlag> =
        if (array == null) emptyList() else (0 until array.length()).map {
            val flag = array.getJSONObject(it)
            CoreFeatureFlag(flag.getString("key"), flag.getBoolean("enabled"))
        }

    private fun settingsOf(json: JSONObject) = CoreAccountSettings(
        features = flagsOf(json.getJSONArray("features")),
        unknownFeatures = flagsOf(json.optJSONArray("unknown_features")),
        contactMode = json.getString("contact_mode"),
        accent = json.getString("accent"),
        readable = json.getBoolean("readable"),
        raw = json.getString("raw"),
    )

    private fun draftOf(json: JSONObject) = CoreAccountSettingsDraft(
        features = flagsOf(json.getJSONArray("features")),
        unknownFeatures = flagsOf(json.optJSONArray("unknown_features")),
        contactMode = json.getString("contact_mode"),
        accent = json.getString("accent"),
        raw = if (json.has("raw") && !json.isNull("raw")) json.getString("raw") else null,
    )

    @Test
    fun theConstantsThisClientMirrorsAreCores() {
        assertEquals(constants.getString("content_type"), ACCOUNT_SETTINGS_CONTENT_TYPE)
        assertEquals(constants.getString("object_id"), ACCOUNT_SETTINGS_ID)
        assertEquals(constants.getString("legacy_object_id"), LEGACY_ACCOUNT_SETTINGS_ID)
        assertEquals(strings(constants.getJSONArray("keys")), accountSettingsKeys())
        // No tasks screen here: every feature the app has is core's, in core's order.
        val features = strings(constants.getJSONArray("features"))
        assertEquals(features.filter { it in FeatureKey.entries.map { f -> f.key } }, FeatureKey.entries.map { it.key })
        assertEquals(strings(constants.getJSONArray("contact_modes")), ContactMode.entries.map { it.key })
        assertEquals(strings(constants.getJSONArray("accents")), AccentKey.entries.map { it.key })
        assertEquals(constants.getString("default_accent"), DEFAULT_ACCENT.key)
    }

    @Test
    fun everyWriteIsByteForByte() {
        val writes = fixture.getJSONArray("writes")
        for (i in 0 until writes.length()) {
            val case = writes.getJSONObject(i)
            assertEquals(case.getString("case"), case.getString("payload"), settingsWrite(draftOf(case.getJSONObject("draft"))))
        }
    }

    @Test
    fun everyReadAgrees() {
        val parses = fixture.getJSONArray("parses")
        for (i in 0 until parses.length()) {
            val case = parses.getJSONObject(i)
            val expected = settingsOf(case.getJSONObject("settings"))
            assertEquals(case.getString("case"), expected, settingsParse(case.getString("raw")))

            val view = AccountSettingsSerialization.parse(case.getString("raw"))
            val shown = expected.features.filter { FeatureKey.from(it.key) != null }
            // The app repairs an account whose only enabled feature is one it has no screen for.
            if (shown.any { it.enabled }) {
                assertEquals(case.getString("case"), shown.map { it.enabled }, FeatureKey.entries.map { view.isEnabled(it) })
            }
            assertEquals(case.getString("case"), expected.accent, view.accent.key)
            assertEquals(case.getString("case"), expected.contactMode, view.contactMode.key)
            val others = (expected.features + expected.unknownFeatures).filter { FeatureKey.from(it.key) == null }
            assertEquals(case.getString("case"), others.associate { it.key to it.enabled }, view.unknownFeatures)
        }
    }

    @Test
    fun everyToggleAgrees() {
        val toggles = fixture.getJSONArray("toggles")
        for (i in 0 until toggles.length()) {
            val case = toggles.getJSONObject(i)
            val before = settingsParse(case.getString("raw"))
            val feature = case.getString("feature")
            assertEquals(case.getString("case"), settingsOf(case.getJSONObject("settings")), settingsWithFeature(before, feature, case.getBoolean("enabled")))
            assertEquals(case.getString("case"), case.getBoolean("can_disable"), canDisableFeature(before, feature))
        }
    }

    @Test
    fun aFlagFromANewerBuildSurvivesAToggleHere() {
        val previous = """{"version":"1.0","features":{"journal":"beta","notes":true},"theme":"dark"}"""
        val next = AccountSettingsSerialization.withFeature(
            AccountSettingsSerialization.parse(previous), FeatureKey.NOTES, false,
        )
        val out = JSONObject(AccountSettingsSerialization.serialize(next, previous))
        assertEquals("beta", out.getJSONObject("features").getString("journal"))
        assertEquals(false, out.getJSONObject("features").getBoolean("notes"))
        assertEquals("dark", out.getString("theme"))
    }

    @Test
    fun aFeatureThisAppHasNoScreenForKeepsItsChoice() {
        val previous = """{"features":{"tasks":false}}"""
        val next = AccountSettingsSerialization.withFeature(
            AccountSettingsSerialization.parse(previous), FeatureKey.NOTES, false,
        )
        val out = JSONObject(AccountSettingsSerialization.serialize(next, previous))
        assertEquals(false, out.getJSONObject("features").getBoolean("tasks"))
    }

    @Test
    fun aNewerSchemaMajorIsRefused() {
        val refused = try {
            AccountSettingsSerialization.serialize(AccountSettings(), """{"version":"9.0"}""")
            "no refusal"
        } catch (_: CoreException.PayloadSchema) {
            "PayloadSchema"
        }
        assertEquals(fixture.getJSONArray("refusals").getJSONObject(0).getString("error"), refused)
    }
}
