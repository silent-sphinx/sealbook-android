package com.sealbook.app.data.settings

import com.sealbook.app.data.model.*
import uniffi.sealbook_core.CoreAccountSettings
import uniffi.sealbook_core.CoreAccountSettingsDraft
import uniffi.sealbook_core.CoreFeatureFlag
import uniffi.sealbook_core.canDisableFeature
import uniffi.sealbook_core.settingsParse
import uniffi.sealbook_core.settingsWithFeature
import uniffi.sealbook_core.settingsWrite

/**
 * The wire form of the account settings object, which core reads and writes.
 *
 * A client that does not know this content type ignores the object, so the
 * toggles degrade to "everything enabled" there rather than breaking that
 * client's sync.
 */
object AccountSettingsSerialization {

    private fun flags(map: Map<String, Boolean>) = map.map { CoreFeatureFlag(it.key, it.value) }

    private fun toCore(settings: AccountSettings) = CoreAccountSettings(
        features = flags(settings.features.mapKeys { it.key.key }),
        unknownFeatures = flags(settings.unknownFeatures),
        contactMode = settings.contactMode.key,
        accent = settings.accent.key,
        displayName = settings.displayName,
        readable = true,
        raw = "",
    )

    /**
     * A feature this app has no screen for is held in
     * [AccountSettings.unknownFeatures], so a save writes it back as it was found
     * rather than as enabled. If that leaves nothing this app can show, the first
     * feature is switched on, as core does for an all-off payload.
     */
    private fun fromCore(core: CoreAccountSettings): AccountSettings {
        val known = core.features.mapNotNull { flag ->
            FeatureKey.from(flag.key)?.let { it to flag.enabled }
        }.toMap().toMutableMap()
        if (known.values.none { it }) known[FeatureKey.entries.first()] = true
        val others = (core.features + core.unknownFeatures)
            .filter { FeatureKey.from(it.key) == null }
            .associate { it.key to it.enabled }
        return AccountSettings(
            features = known,
            contactMode = ContactMode.from(core.contactMode),
            accent = AccentKey.from(core.accent),
            displayName = core.displayName,
            unknownFeatures = others,
        )
    }

    /** Throws if [previousRaw] is from a newer schema major. */
    fun serialize(settings: AccountSettings, previousRaw: String? = null): String =
        settingsWrite(
            CoreAccountSettingsDraft(
                features = flags(settings.features.mapKeys { it.key.key }),
                unknownFeatures = flags(settings.unknownFeatures),
                contactMode = settings.contactMode.key,
                accent = settings.accent.key,
                displayName = settings.displayName,
                raw = previousRaw,
            )
        )

    /** An unreadable payload reads as the default: everything enabled. */
    fun parse(raw: String): AccountSettings = fromCore(settingsParse(raw))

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
        val core = toCore(settings)
        if (!enabled && !canDisableFeature(core, feature.key)) return settings
        return fromCore(settingsWithFeature(core, feature.key, enabled))
    }
}
