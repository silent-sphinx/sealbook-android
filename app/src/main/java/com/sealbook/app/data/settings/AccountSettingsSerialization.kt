package com.sealbook.app.data.settings

import com.sealbook.app.data.model.*
import com.sealbook.app.data.payload.PAYLOAD_SCHEMA_VERSION
import com.sealbook.app.data.payload.mergePayload
import org.json.JSONObject

/**
 * The wire form of the account settings object.
 *
 * A client that does not know this content type ignores the object, so the
 * toggles degrade to "everything enabled" there rather than breaking that
 * client's sync.
 */
object AccountSettingsSerialization {

    private val SETTINGS_KEYS = listOf("@type", "version", "features", "contactMode", "accent")

    fun serialize(settings: AccountSettings, previousRaw: String? = null): String {
        val features = JSONObject()
        for (feature in FeatureKey.entries) {
            features.put(feature.key, settings.isEnabled(feature))
        }
        val root = JSONObject().apply {
            put("@type", "AccountSettings")
            put("version", PAYLOAD_SCHEMA_VERSION)
            put("features", features)
            put("contactMode", settings.contactMode.key)
            put("accent", settings.accent.key)
        }
        return mergePayload(previousRaw, root, SETTINGS_KEYS)
    }

    fun parse(raw: String): AccountSettings {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            // An unreadable payload must not take the vault down or hide a
            // feature the user still has data in, so it reads as the default:
            // everything enabled.
            return AccountSettings()
        }
        return normalize(
            root.optJSONObject("features"),
            root.optString("contactMode"),
            root.optString("accent"),
        )
    }

    /**
     * Coerces any stored shape into the three flags, keeping the "at least one
     * on" rule.
     *
     * A missing or non-boolean flag is enabled: a build that predates a feature
     * writes no flag for it, and that must not read back as the user having
     * turned it off. An all-off payload is a client that ignored the rule, and
     * is repaired to the first feature rather than left as a vault with nothing
     * in it.
     */
    fun normalize(features: JSONObject?, mode: String?, accent: String?): AccountSettings {
        val flags = mutableMapOf<FeatureKey, Boolean>()
        for (feature in FeatureKey.entries) {
            flags[feature] = features?.opt(feature.key) != false
        }
        if (flags.values.none { it }) {
            flags[FeatureKey.entries.first()] = true
        }
        return AccountSettings(
            features = flags,
            contactMode = ContactMode.from(mode),
            accent = AccentKey.from(accent),
        )
    }

    /**
     * The settings with one feature flipped, or the settings unchanged when the
     * change would leave the account with no features at all.
     *
     * The rule is enforced here as well as in the UI, so a caller cannot write
     * an empty account by skipping a disabled switch.
     */
    fun withFeature(
        settings: AccountSettings,
        feature: FeatureKey,
        enabled: Boolean,
    ): AccountSettings {
        if (!enabled && !settings.canDisable(feature)) return settings
        val flags = settings.features.toMutableMap()
        flags[feature] = enabled
        if (flags.values.none { it }) flags[FeatureKey.entries.first()] = true
        return settings.copy(features = flags)
    }
}
