package com.sealbook.app.data.contact

import com.sealbook.app.data.model.*
import org.json.JSONObject
import uniffi.sealbook_core.CoreContactProfile
import uniffi.sealbook_core.CoreFoodPolarity
import uniffi.sealbook_core.CoreProfileCareer
import uniffi.sealbook_core.CoreProfileCustom
import uniffi.sealbook_core.CoreProfileFood
import uniffi.sealbook_core.CoreProfileLifeEvent
import uniffi.sealbook_core.CoreProfilePerson
import uniffi.sealbook_core.CoreProfilePet
import uniffi.sealbook_core.CoreProfileRelationship
import uniffi.sealbook_core.contactProfileParse
import uniffi.sealbook_core.contactProfileWrite
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.Month
import java.util.Locale

/**
 * The `sealbook:profile` half of a card.
 *
 * One vendor property rather than a mapping onto JSContact's own objects: every
 * section needs a field the standard shape lacks (a per-entry note, a date
 * range, a like/dislike polarity), so a half-mapping would split each section
 * between a standard object and a sidecar keyed by a join id.
 */
object ContactProfileSerialization {

    private fun String?.clean(): String =
        this?.trim()?.take(MAX_PROFILE_TEXT_CHARS) ?: ""

    fun sectionIsEmpty(profile: ContactProfile, section: ProfileSection): Boolean = when (section) {
        ProfileSection.HOW_WE_MET -> profile.howWeMet.clean().isEmpty()
        ProfileSection.INTERESTS -> profile.interests.none { it.value.clean().isNotEmpty() }
        ProfileSection.MUSIC -> profile.music.none { it.value.clean().isNotEmpty() }
        ProfileSection.FOOD -> profile.food.none { it.value.clean().isNotEmpty() }
        ProfileSection.TIMELINE -> profile.timeline.none { it.title.clean().isNotEmpty() }
        ProfileSection.CAREER -> profile.career.none {
            it.organization.clean().isNotEmpty() || it.title.clean().isNotEmpty()
        }
        ProfileSection.PETS -> profile.pets.none { it.name.clean().isNotEmpty() }
        ProfileSection.RELATIONSHIPS -> profile.relationships.none { it.name.clean().isNotEmpty() }
        ProfileSection.FAMILY -> profile.family.none { it.name.clean().isNotEmpty() }
        ProfileSection.FRIENDS -> profile.friends.none { it.name.clean().isNotEmpty() }
    }

    fun isEmpty(profile: ContactProfile?): Boolean {
        if (profile == null) return true
        return ProfileSection.entries.all { sectionIsEmpty(profile, it) } &&
            profile.custom.none { it.title.clean().isNotEmpty() || it.text.clean().isNotEmpty() }
    }

    /** The sections with something in them, in display order. */
    fun filledSections(profile: ContactProfile): List<ProfileSection> =
        ProfileSection.entries.filter { !sectionIsEmpty(profile, it) }

    /**
     * The profile as it sits in the card, or null when nothing is filled in so an
     * empty profile adds no bytes and no key. Core writes it.
     */
    fun serialize(profile: ContactProfile?): JSONObject? {
        if (profile == null) return null
        return contactProfileWrite(toCore(profile))?.let { JSONObject(it) }
    }

    /**
     * A profile off a raw card. Entries that cannot be read are dropped rather
     * than failing the card, the same rule the note table sidecar follows.
     */
    fun parse(value: Any?): ContactProfile? {
        val raw = value as? JSONObject ?: return null
        return contactProfileParse(raw.toString())?.let(::fromCore)
    }

    fun toCore(profile: ContactProfile): CoreContactProfile = CoreContactProfile(
        howWeMet = profile.howWeMet,
        interests = profile.interests.map { it.value },
        music = profile.music.map { it.value },
        food = profile.food.map {
            CoreProfileFood(
                polarity = if (it.polarity == FoodPolarity.DISLIKE) CoreFoodPolarity.DISLIKE else CoreFoodPolarity.LIKE,
                value = it.value,
                note = it.note,
            )
        },
        pets = profile.pets.map { CoreProfilePet(name = it.name, species = it.species, note = it.note) },
        career = profile.career.map {
            CoreProfileCareer(
                organization = it.organization,
                title = it.title,
                start = it.start,
                end = it.end,
                note = it.note,
            )
        },
        relationships = profile.relationships.map {
            CoreProfileRelationship(
                name = it.name,
                kind = it.kind,
                start = it.start,
                end = it.end,
                current = it.current == true,
                note = it.note,
            )
        },
        timeline = profile.timeline.map {
            CoreProfileLifeEvent(title = it.title, date = it.date, description = it.description)
        },
        family = profile.family.map(::personTo),
        friends = profile.friends.map(::personTo),
        colleagues = profile.colleagues.map(::personTo),
        custom = profile.custom.map { CoreProfileCustom(title = it.title, text = it.text) },
        extra = profile.extra,
    )

    private fun personTo(row: ContactPerson) = CoreProfilePerson(
        name = row.name,
        relation = row.relation,
        note = row.note,
        contactId = row.contactId,
    )

    private fun personFrom(row: CoreProfilePerson) = ContactPerson(
        name = row.name,
        relation = row.relation,
        note = row.note,
        contactId = row.contactId,
    )

    fun fromCore(profile: CoreContactProfile): ContactProfile = ContactProfile(
        howWeMet = profile.howWeMet,
        interests = profile.interests.map { ContactTag(value = it) },
        music = profile.music.map { ContactTag(value = it) },
        food = profile.food.map {
            ContactFood(
                polarity = if (it.polarity == CoreFoodPolarity.DISLIKE) FoodPolarity.DISLIKE else FoodPolarity.LIKE,
                value = it.value,
                note = it.note,
            )
        },
        pets = profile.pets.map { ContactPet(name = it.name, species = it.species, note = it.note) },
        career = profile.career.map {
            ContactCareer(
                organization = it.organization,
                title = it.title,
                start = it.start,
                end = it.end,
                note = it.note,
            )
        },
        relationships = profile.relationships.map {
            ContactRelationship(
                name = it.name,
                kind = it.kind,
                start = it.start,
                end = it.end,
                current = if (it.current) true else null,
                note = it.note,
            )
        },
        timeline = profile.timeline.map {
            ContactLifeEvent(title = it.title, date = it.date, description = it.description)
        },
        family = profile.family.map(::personFrom),
        friends = profile.friends.map(::personFrom),
        colleagues = profile.colleagues.map(::personFrom),
        custom = profile.custom.map { ContactCustomSection(title = it.title, text = it.text) },
        extra = profile.extra,
    )

    /** Profile text folded into the contact search haystack. */
    fun searchText(profile: ContactProfile?): String {
        if (profile == null) return ""
        val parts = mutableListOf<String?>()
        parts.add(profile.howWeMet)
        (profile.interests + profile.music).forEach { parts.add(it.value) }
        profile.food.forEach { parts.add(it.value); parts.add(it.note) }
        profile.pets.forEach { parts.add(it.name); parts.add(it.species); parts.add(it.note) }
        profile.career.forEach { parts.add(it.organization); parts.add(it.title); parts.add(it.note) }
        profile.relationships.forEach { parts.add(it.name); parts.add(it.kind); parts.add(it.note) }
        profile.timeline.forEach { parts.add(it.title); parts.add(it.description) }
        (profile.family + profile.friends).forEach {
            parts.add(it.name); parts.add(it.relation); parts.add(it.note)
        }
        profile.custom.forEach { parts.add(it.title); parts.add(it.text) }
        return parts.filterNot { it.isNullOrBlank() }.joinToString(" ")
    }

    /** How much of a date a value states. Each precision has its own picker. */
    enum class DatePrecision { YEAR, MONTH, DAY }

    private val YEAR = Regex("^\\d{4}$")
    private val YEAR_MONTH = Regex("^\\d{4}-\\d{2}$")
    private val FULL_DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    /** The precision a stored value is written at, or null if not an ISO date. */
    fun precisionOf(value: String): DatePrecision? = when {
        YEAR.matches(value) -> DatePrecision.YEAR
        YEAR_MONTH.matches(value) -> DatePrecision.MONTH
        FULL_DATE.matches(value) -> DatePrecision.DAY
        else -> null
    }

    /**
     * Re-cuts a value to a new precision, keeping what the old one already said.
     *
     * Widening invents the first month or day rather than clearing the field:
     * the user asked for the finer precision and is about to set it, and
     * dropping the year they had typed would be the worse answer.
     */
    fun atPrecision(value: String, precision: DatePrecision): String {
        val year = Regex("^(\\d{4})").find(value)?.groupValues?.get(1) ?: return ""
        if (precision == DatePrecision.YEAR) return year
        val month = Regex("^\\d{4}-(\\d{2})").find(value)?.groupValues?.get(1) ?: "01"
        if (precision == DatePrecision.MONTH) return "$year-$month"
        val day = Regex("^\\d{4}-\\d{2}-(\\d{2})").find(value)?.groupValues?.get(1) ?: "01"
        return "$year-$month-$day"
    }

    private val PARTIAL = Regex("^(\\d{4})(?:-(\\d{2}))?(?:-(\\d{2}))?$")

    /**
     * Accepts `YYYY`, `YYYY-MM` and `YYYY-MM-DD`. Anything else is a string the
     * user typed and is shown back verbatim rather than rejected.
     */
    fun formatPartialDate(value: String?, locale: Locale = Locale.getDefault(Locale.Category.FORMAT)): String {
        val text = value?.trim() ?: return ""
        val match = PARTIAL.find(text) ?: return text
        val (year, month, day) = match.destructured
        if (month.isEmpty()) return year
        return try {
            if (day.isEmpty()) {
                "${Month.of(month.toInt()).getDisplayName(TextStyle.FULL_STANDALONE, locale)} $year"
            } else {
                LocalDate.of(year.toInt(), month.toInt(), day.toInt())
                    .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
            }
        } catch (_: java.time.DateTimeException) {
            text
        }
    }

    /**
     * A stored `YYYY-MM-DD` in the region's short-but-unambiguous form, for
     * fields: "21 Oct 2026" in the UK, "Oct 21, 2026" in the US. Storage stays
     * ISO; this is display only.
     */
    fun formatFieldDate(value: String, locale: Locale = Locale.getDefault(Locale.Category.FORMAT)): String = try {
        LocalDate.parse(value.trim())
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    } catch (_: java.time.DateTimeException) {
        value
    }

    /** `start` to `end` as one label, with an open end reading as "Present". */
    fun formatDateRange(start: String?, end: String?): String {
        val from = formatPartialDate(start)
        val to = formatPartialDate(end)
        return when {
            from.isNotEmpty() && to.isNotEmpty() -> "$from - $to"
            from.isNotEmpty() -> "$from - Present"
            else -> to
        }
    }
}
