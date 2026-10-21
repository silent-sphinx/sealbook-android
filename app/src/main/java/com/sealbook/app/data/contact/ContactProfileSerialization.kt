package com.sealbook.app.data.contact

import com.sealbook.app.data.model.*
import org.json.JSONArray
import org.json.JSONObject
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

    private fun String?.cleanOrNull(): String? = clean().ifEmpty { null }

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

    private fun tagList(rows: List<ContactTag>): JSONArray? {
        val values = rows.mapNotNull { it.value.cleanOrNull() }.take(MAX_PROFILE_ENTRIES)
        return if (values.isEmpty()) null else JSONArray(values)
    }

    private fun <T> entryList(rows: List<T>, build: (T) -> JSONObject?): JSONArray? {
        val out = JSONArray()
        for (row in rows) {
            val body = build(row) ?: continue
            out.put(body)
            if (out.length() >= MAX_PROFILE_ENTRIES) break
        }
        return if (out.length() == 0) null else out
    }

    private fun JSONObject.putIfPresent(key: String, value: String?) {
        val cleaned = value.cleanOrNull()
        if (cleaned != null) put(key, cleaned)
    }

    /**
     * The profile as it sits in the card, or null when nothing is filled in so
     * an empty profile adds no bytes and no key.
     *
     * Every optional field is omitted rather than written null, so a reader that
     * predates it sees the shape it expects.
     */
    fun serialize(profile: ContactProfile?): JSONObject? {
        if (isEmpty(profile) || profile == null) return null
        val body = JSONObject()
        body.put("@type", "SealbookProfile")
        body.put("version", "1.0")

        body.putIfPresent("howWeMet", profile.howWeMet)
        tagList(profile.interests)?.let { body.put("interests", it) }
        tagList(profile.music)?.let { body.put("music", it) }

        entryList(profile.food) { row ->
            val value = row.value.cleanOrNull() ?: return@entryList null
            JSONObject().apply {
                put("polarity", row.polarity.key)
                put("value", value)
                putIfPresent("note", row.note)
            }
        }?.let { body.put("food", it) }

        entryList(profile.pets) { row ->
            val name = row.name.cleanOrNull() ?: return@entryList null
            JSONObject().apply {
                put("name", name)
                putIfPresent("species", row.species)
                putIfPresent("note", row.note)
            }
        }?.let { body.put("pets", it) }

        entryList(profile.career) { row ->
            val organization = row.organization.cleanOrNull()
            val title = row.title.cleanOrNull()
            if (organization == null && title == null) return@entryList null
            JSONObject().apply {
                if (organization != null) put("organization", organization)
                if (title != null) put("title", title)
                putIfPresent("start", row.start)
                putIfPresent("end", row.end)
                putIfPresent("note", row.note)
            }
        }?.let { body.put("career", it) }

        entryList(profile.relationships) { row ->
            val name = row.name.cleanOrNull() ?: return@entryList null
            JSONObject().apply {
                put("name", name)
                putIfPresent("kind", row.kind)
                putIfPresent("start", row.start)
                if (row.current == true) {
                    put("current", true)
                } else {
                    putIfPresent("end", row.end)
                }
                putIfPresent("note", row.note)
            }
        }?.let { body.put("relationships", it) }

        entryList(profile.timeline) { row ->
            val title = row.title.cleanOrNull() ?: return@entryList null
            JSONObject().apply {
                put("title", title)
                putIfPresent("date", row.date)
                putIfPresent("description", row.description)
            }
        }?.let { body.put("timeline", it) }

        entryList(profile.family) { peopleEntry(it) }?.let { body.put("family", it) }
        entryList(profile.friends) { peopleEntry(it) }?.let { body.put("friends", it) }

        entryList(profile.custom) { row ->
            val title = row.title.cleanOrNull()
            val text = row.text.cleanOrNull()
            if (title == null && text == null) return@entryList null
            JSONObject().apply {
                if (title != null) put("title", title)
                if (text != null) put("text", text)
            }
        }?.let { body.put("custom", it) }

        return body
    }

    private fun peopleEntry(row: ContactPerson): JSONObject? {
        val name = row.name.cleanOrNull() ?: return null
        return JSONObject().apply {
            put("name", name)
            putIfPresent("relation", row.relation)
            putIfPresent("note", row.note)
            val cid = row.contactId.cleanOrNull()
            if (cid != null) put("contactId", cid)
        }
    }

    private fun JSONObject.str(key: String): String =
        if (isNull(key)) "" else optString(key, "").clean()

    private fun JSONObject.strOrNull(key: String): String? = str(key).ifEmpty { null }

    private fun objects(raw: JSONObject, key: String): List<JSONObject> {
        val array = raw.optJSONArray(key) ?: return emptyList()
        return (0 until minOf(array.length(), MAX_PROFILE_ENTRIES)).mapNotNull {
            array.optJSONObject(it)
        }
    }

    private fun tags(raw: JSONObject, key: String): List<ContactTag> {
        val array = raw.optJSONArray(key) ?: return emptyList()
        return (0 until minOf(array.length(), MAX_PROFILE_ENTRIES))
            .map { array.optString(it, "").clean() }
            .filter { it.isNotEmpty() }
            .map { ContactTag(value = it) }
    }

    /**
     * A profile off a raw card. Entries that cannot be read are dropped rather
     * than failing the card, the same rule the note table sidecar follows.
     */
    fun parse(value: Any?): ContactProfile? {
        val raw = value as? JSONObject ?: return null
        val profile = ContactProfile(
            howWeMet = raw.strOrNull("howWeMet"),
            interests = tags(raw, "interests"),
            music = tags(raw, "music"),
            food = objects(raw, "food").mapNotNull { entry ->
                val text = entry.strOrNull("value") ?: return@mapNotNull null
                ContactFood(
                    polarity = FoodPolarity.from(entry.optString("polarity", "")),
                    value = text,
                    note = entry.strOrNull("note"),
                )
            },
            pets = objects(raw, "pets").mapNotNull { entry ->
                val name = entry.strOrNull("name") ?: return@mapNotNull null
                ContactPet(
                    name = name,
                    species = entry.strOrNull("species"),
                    note = entry.strOrNull("note"),
                )
            },
            career = objects(raw, "career").mapNotNull { entry ->
                val organization = entry.str("organization")
                val title = entry.strOrNull("title")
                if (organization.isEmpty() && title == null) return@mapNotNull null
                ContactCareer(
                    organization = organization,
                    title = title,
                    start = entry.strOrNull("start"),
                    end = entry.strOrNull("end"),
                    note = entry.strOrNull("note"),
                )
            },
            relationships = objects(raw, "relationships").mapNotNull { entry ->
                val name = entry.strOrNull("name") ?: return@mapNotNull null
                val current = if (entry.optBoolean("current", false)) true else null
                ContactRelationship(
                    name = name,
                    kind = entry.strOrNull("kind") ?: RELATIONSHIP_KINDS.first(),
                    start = entry.strOrNull("start"),
                    end = if (current == true) null else entry.strOrNull("end"),
                    current = current,
                    note = entry.strOrNull("note"),
                )
            },
            timeline = objects(raw, "timeline").mapNotNull { entry ->
                val title = entry.strOrNull("title") ?: return@mapNotNull null
                ContactLifeEvent(
                    title = title,
                    date = entry.strOrNull("date"),
                    description = entry.strOrNull("description"),
                )
            },
            family = objects(raw, "family").mapNotNull { person(it) },
            friends = objects(raw, "friends").mapNotNull { person(it) },
            custom = objects(raw, "custom").mapNotNull { entry ->
                val title = entry.str("title")
                val text = entry.str("text")
                if (title.isEmpty() && text.isEmpty()) return@mapNotNull null
                ContactCustomSection(title = title, text = text)
            },
        )
        return if (isEmpty(profile)) null else profile
    }

    private fun person(entry: JSONObject): ContactPerson? {
        val name = entry.strOrNull("name") ?: return null
        return ContactPerson(
            name = name,
            relation = entry.strOrNull("relation"),
            note = entry.strOrNull("note"),
            contactId = entry.strOrNull("contactId"),
        )
    }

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
