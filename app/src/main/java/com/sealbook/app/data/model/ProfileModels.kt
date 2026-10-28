package com.sealbook.app.data.model

import java.util.UUID

private fun newId(): String = UUID.randomUUID().toString()

/**
 * A free-text row that is only a string on the wire. The id exists so a list
 * keeps a stable key across a delete; it is generated on parse rather than
 * stored.
 */
data class ContactTag(
    val id: String = newId(),
    val value: String = "",
)

enum class FoodPolarity(val key: String) {
    LIKE("like"),
    DISLIKE("dislike");

    companion object {
        fun from(key: String?): FoodPolarity = if (key == "dislike") DISLIKE else LIKE
    }
}

data class ContactFood(
    val id: String = newId(),
    val polarity: FoodPolarity = FoodPolarity.LIKE,
    val value: String = "",
    val note: String? = null,
)

data class ContactPet(
    val id: String = newId(),
    val name: String = "",
    val species: String? = null,
    val note: String? = null,
)

/**
 * Dates on the relationship sections are partial ISO strings (`YYYY`,
 * `YYYY-MM`, `YYYY-MM-DD`): a job or a life event often has only a year.
 */
data class ContactCareer(
    val id: String = newId(),
    val organization: String = "",
    val title: String? = null,
    val start: String? = null,
    val end: String? = null,
    val note: String? = null,
)

data class ContactRelationship(
    val id: String = newId(),
    val name: String = "",
    val kind: String = RELATIONSHIP_KINDS.first(),
    val start: String? = null,
    val end: String? = null,
    /** Marks an ongoing relationship. A badge is shown; `end` is suppressed on serialize. */
    val current: Boolean? = null,
    val note: String? = null,
)

data class ContactLifeEvent(
    val id: String = newId(),
    val title: String = "",
    val date: String? = null,
    val description: String? = null,
)

/** Family and friends share a shape; only family shows the relation field. */
data class ContactPerson(
    val id: String = newId(),
    val name: String = "",
    val relation: String? = null,
    val note: String? = null,
    /** When set, this entry is linked to another contact in the vault. */
    val contactId: String? = null,
)

/**
 * A user-titled free-text section. Several may exist, so these live in a list
 * of their own rather than in `ProfileSection`, which is a fixed set.
 */
data class ContactCustomSection(
    val id: String = newId(),
    val title: String = "",
    val text: String = "",
)

/**
 * The relationship-manager half of a contact, carried in the card under
 * `sealbook:profile`. Stored whatever the account's contact mode is, so turning
 * basic contacts back on hides it rather than dropping it.
 */
data class ContactProfile(
    val howWeMet: String? = null,
    val interests: List<ContactTag> = emptyList(),
    val music: List<ContactTag> = emptyList(),
    val food: List<ContactFood> = emptyList(),
    val pets: List<ContactPet> = emptyList(),
    val career: List<ContactCareer> = emptyList(),
    val relationships: List<ContactRelationship> = emptyList(),
    val timeline: List<ContactLifeEvent> = emptyList(),
    val family: List<ContactPerson> = emptyList(),
    val friends: List<ContactPerson> = emptyList(),
    /** Nothing here shows this section; it is carried so a save does not delete it. */
    val colleagues: List<ContactPerson> = emptyList(),
    val custom: List<ContactCustomSection> = emptyList(),
    /**
     * Sections a later build added, as a JSON object. Nothing here reads it; it
     * rides through a save so the writer puts it back.
     */
    val extra: String = "{}",
)

enum class ProfileSection(val key: String, val label: String) {
    HOW_WE_MET("howWeMet", "How We Met"),
    INTERESTS("interests", "Interests"),
    FOOD("food", "Food Likes & Dislikes"),
    MUSIC("music", "Music Tastes"),
    PETS("pets", "Pets"),
    CAREER("career", "Career History"),
    RELATIONSHIPS("relationships", "Relationship History"),
    TIMELINE("timeline", "Life Events"),
    FAMILY("family", "Family"),
    FRIENDS("friends", "Friends"),
}

val RELATIONSHIP_KINDS = listOf(
    "Partner",
    "Spouse",
    "Ex-partner",
    "Ex-spouse",
    "Engaged",
    "Dating",
)

/**
 * The relationship sections ride in the card under one vendor property, next to
 * `sealbook:addressBookId`.
 */
const val CONTACT_PROFILE_PROP = "sealbook:profile"

/** Longest free-text entry. */
const val MAX_PROFILE_TEXT_CHARS = 1024

/** Entries per section. Guards the card's padded size, not correctness. */
const val MAX_PROFILE_ENTRIES = 64
