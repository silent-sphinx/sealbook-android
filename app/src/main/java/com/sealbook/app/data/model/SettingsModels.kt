package com.sealbook.app.data.model

/** The six things the vault holds, and the six screens that show them. */
enum class FeatureKey(val key: String, val label: String) {
    CONTACTS("contacts", "Contacts"),
    CALENDAR("calendar", "Calendar"),
    NOTES("notes", "Notes"),
    BOOKMARKS("bookmarks", "Bookmarks"),
    TASKS("tasks", "Tasks"),
    DRIVE("drive", "Drive");

    companion object {
        fun from(key: String?): FeatureKey? = entries.firstOrNull { it.key == key }
    }
}

/**
 * How much of a contact the form shows. `BASIC` is the default: the relationship
 * sections are for someone keeping a history on people, and an address book
 * should not open as a ten-section form for everyone else.
 */
enum class ContactMode(val key: String, val label: String) {
    BASIC("basic", "Basic"),
    DETAILED("detailed", "Detailed");

    companion object {
        fun from(key: String?): ContactMode = if (key == "detailed") DETAILED else BASIC
    }
}

/**
 * The accent the UI is tinted with. `base` and `dim` mirror `ACCENT_COLORS` in
 * `sealbook-web/src/lib/accountSettings.ts`, so the two clients show an account
 * the same colour.
 */
/** `base` and `dim` are the dark theme's pair; the light pair is darker so it keeps contrast on a pale ground. */
enum class AccentKey(
    val key: String,
    val label: String,
    val base: Long,
    val dim: Long,
    val lightBase: Long,
    val lightDim: Long,
) {
    BLUE("blue", "Blue", 0xFF7AA2F7, 0xFF5A7FCF, 0xFF3568C9, 0xFF2A54A3),
    CYAN("cyan", "Cyan", 0xFF7DCFFF, 0xFF58A3D4, 0xFF0A76A3, 0xFF075F84),
    GREEN("green", "Green", 0xFF9ECE6A, 0xFF78A44E, 0xFF3F7D1F, 0xFF32661A),
    AMBER("amber", "Amber", 0xFFE0AF68, 0xFFB4884B, 0xFF946000, 0xFF7A4F00),
    ROSE("rose", "Rose", 0xFFF0859B, 0xFFC66076, 0xFFC2375A, 0xFFA02A49),
    PURPLE("purple", "Purple", 0xFFBB9AF7, 0xFF9377CF, 0xFF7547C9, 0xFF5E38A3);

    companion object {
        /** Anything other than a known accent is the default, as for the contact mode. */
        fun from(key: String?): AccentKey = entries.firstOrNull { it.key == key } ?: DEFAULT_ACCENT
    }
}

val DEFAULT_ACCENT = AccentKey.BLUE

data class AccountSettings(
    val features: Map<FeatureKey, Boolean> = FeatureKey.entries.associateWith { true },
    val contactMode: ContactMode = ContactMode.BASIC,
    val accent: AccentKey = DEFAULT_ACCENT,
    /** What to call the person when greeting them, or null until they choose. */
    val displayName: String? = null,
    /** Flags from a newer build, carried through a save untouched. */
    val unknownFeatures: Map<String, Boolean> = emptyMap(),
) {
    fun isEnabled(feature: FeatureKey): Boolean = features[feature] != false

    val enabled: List<FeatureKey> get() = FeatureKey.entries.filter { isEnabled(it) }

    val isDetailedContacts: Boolean get() = contactMode == ContactMode.DETAILED

    /** False for the last enabled feature, which is the one the rule protects. */
    fun canDisable(feature: FeatureKey): Boolean =
        isEnabled(feature) && enabled.size > 1
}

/**
 * Account settings live in the vault as one sealed object, not as a server
 * field: the server is not trusted with vault contents, and an object is what
 * already syncs to every device. A client that does not know this content type
 * ignores the object, so the toggles degrade to "everything enabled" there
 * rather than breaking that client's sync.
 */
const val ACCOUNT_SETTINGS_CONTENT_TYPE = "application/sealbook.settings+json"

/**
 * Fixed id, continuing the well-known ids in
 * `sealbook/crates/sealbook-protocol/src/lib.rs`. One id per account means a
 * second device edits the same object instead of creating a rival copy.
 */
const val ACCOUNT_SETTINGS_ID = "00000000-0000-0000-0000-000000000004"

/** Where these settings used to live, read only to migrate them off it. */
const val LEGACY_ACCOUNT_SETTINGS_ID = "00000000-0000-0000-0000-000000000003"
