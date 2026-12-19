package com.sealbook.app.data.contact

import com.sealbook.app.data.model.*
import org.json.JSONObject
import uniffi.sealbook_core.CoreContactProfile
import uniffi.sealbook_core.CoreFoodPolarity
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
        ProfileSection.PETS -> profile.pets.none { it.name.clean().isNotEmpty() }
        ProfileSection.RELATIONSHIPS -> profile.relationships.none { it.name.clean().isNotEmpty() }
        ProfileSection.FAMILY -> profile.family.none { it.name.clean().isNotEmpty() }
        ProfileSection.FRIENDS -> profile.friends.none { it.name.clean().isNotEmpty() }
        ProfileSection.COLLEAGUES -> profile.colleagues.none { it.name.clean().isNotEmpty() }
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
        career = emptyList(),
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
        profile.relationships.forEach { parts.add(it.name); parts.add(it.kind); parts.add(it.note) }
        profile.timeline.forEach { parts.add(it.title); parts.add(it.description) }
        (profile.family + profile.friends + profile.colleagues).forEach {
            parts.add(it.name); parts.add(it.relation); parts.add(it.note)
        }
        profile.custom.forEach { parts.add(it.title); parts.add(it.text) }
        return parts.filterNot { it.isNullOrBlank() }.joinToString(" ")
    }

    private val PARTIAL = Regex("^(\\d{4})(?:-(\\d{2}))?(?:-(\\d{2}))?$")

    /** A day and month with no year, `--MM-DD`, as a birthday kept without its year is stored. */
    private val YEARLESS = Regex("^--(\\d{2})-(\\d{2})$")

    /** The month and day of a stored `--MM-DD`, or null when it is not a real day. 29 February counts. */
    private fun yearlessParts(value: String): Pair<Int, Int>? {
        val (month, day) = YEARLESS.find(value.trim())?.destructured ?: return null
        val m = month.toInt()
        val d = day.toInt()
        return (m to d).takeIf { runCatching { LocalDate.of(2000, m, d) }.isSuccess }
    }

    /**
     * The day, month and year of a partial date as edited. Blank month and day
     * are absent precision; a year short of four digits is still being typed.
     */
    data class DateParts(val year: String = "", val month: String = "", val day: String = "") {
        /** The ISO value these parts store, or blank until the year is complete. */
        val stored: String
            get() = store(allowNoYear = false)

        /**
         * As [stored], and where [allowNoYear], a month and day with the year
         * left blank store as `--MM-DD`. A year part way typed stores nothing.
         */
        fun store(allowNoYear: Boolean): String = when {
            year.length == 4 -> listOf(year, month, day).filter { it.isNotEmpty() }.joinToString("-")
            allowNoYear && year.isEmpty() && month.isNotEmpty() && day.isNotEmpty() -> "--$month-$day"
            else -> ""
        }
    }

    /** The parts of a stored `YYYY`, `YYYY-MM` or `YYYY-MM-DD`, or null for anything else. */
    fun dateParts(value: String): DateParts? {
        yearlessParts(value)?.let { (month, day) -> return DateParts("", "%02d".format(month), "%02d".format(day)) }
        val (year, month, day) = PARTIAL.find(value)?.destructured ?: return null
        return DateParts(year, month, day)
    }

    /** Days in the month, with 31 before a month is chosen and a leap year before a full year. */
    fun daysIn(year: String, month: String): Int {
        val m = month.toIntOrNull()?.takeIf { it in 1..12 } ?: return 31
        val y = year.takeIf { it.length == 4 }?.toIntOrNull() ?: 2000
        return java.time.YearMonth.of(y, m).lengthOfMonth()
    }

    /** Drops a day without a month, or one the month does not have. */
    fun normalize(parts: DateParts): DateParts {
        val day = parts.day.takeIf {
            parts.month.isNotEmpty() && it.isNotEmpty() && it.toInt() <= daysIn(parts.year, parts.month)
        } ?: ""
        return parts.copy(day = day)
    }

    /**
     * Accepts `YYYY`, `YYYY-MM` and `YYYY-MM-DD`. Anything else is a string the
     * user typed and is shown back verbatim rather than rejected.
     */
    fun formatPartialDate(
        value: String?,
        locale: Locale = Locale.getDefault(Locale.Category.FORMAT),
        short: Boolean = false,
    ): String {
        val text = value?.trim() ?: return ""
        yearlessParts(text)?.let { (month, day) -> return formatMonthDay(month, day, locale, short) }
        val match = PARTIAL.find(text) ?: return text
        val (year, month, day) = match.destructured
        if (month.isEmpty()) return year
        return try {
            if (day.isEmpty()) {
                val style = if (short) TextStyle.SHORT_STANDALONE else TextStyle.FULL_STANDALONE
                "${Month.of(month.toInt()).getDisplayName(style, locale)} $year"
            } else {
                val style = if (short) FormatStyle.MEDIUM else FormatStyle.LONG
                LocalDate.of(year.toInt(), month.toInt(), day.toInt())
                    .format(DateTimeFormatter.ofLocalizedDate(style).withLocale(locale))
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

    /** "25 November" or "November 25", in the order the locale writes a long date. */
    private fun formatMonthDay(month: Int, day: Int, locale: Locale, short: Boolean): String {
        val name = Month.of(month)
            .getDisplayName(if (short) TextStyle.SHORT else TextStyle.FULL, locale)
        val pattern = java.time.format.DateTimeFormatterBuilder.getLocalizedDateTimePattern(
            FormatStyle.LONG, null, java.time.chrono.IsoChronology.INSTANCE, locale,
        )
        val dayFirst = pattern.indexOf('d') < pattern.indexOf('M')
        return if (dayFirst) "$day $name" else "$name $day"
    }

    private val LOOSE_PARTIAL = Regex("^(\\d{4})(?:-(\\d{1,2}))?(?:-(\\d{1,2}))?$")

    /**
     * A chronological sort key for a life event's date, so a month or a year
     * lands in its place among full dates rather than below them. Null for a
     * date that is missing or was typed as free text.
     */
    fun lifeEventOrder(value: String?): Int? {
        val text = value?.trim().orEmpty()
        val (year, month, day) = LOOSE_PARTIAL.find(text)?.destructured ?: return null
        return year.toInt() * 10_000 + (month.toIntOrNull() ?: 0) * 100 + (day.toIntOrNull() ?: 0)
    }

    /** Oldest first, with undated events kept in entry order at the end, matching the web client. */
    fun chronological(rows: List<ContactLifeEvent>): List<ContactLifeEvent> =
        rows.sortedWith(compareBy(nullsLast()) { lifeEventOrder(it.date) })

    /** `start` to `end` as one label, with an open end reading as "Present". */
    fun formatDateRange(
        start: String?,
        end: String?,
        locale: Locale = Locale.getDefault(Locale.Category.FORMAT),
        short: Boolean = false,
    ): String {
        val from = formatPartialDate(start, locale, short)
        val to = formatPartialDate(end, locale, short)
        return when {
            from.isNotEmpty() && to.isNotEmpty() -> "$from - $to"
            from.isNotEmpty() -> "$from - Present"
            else -> to
        }
    }
}
