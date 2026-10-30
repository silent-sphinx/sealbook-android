package com.sealbook.app.ui.contacts

import com.sealbook.app.data.orderedByName
import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import java.text.Normalizer
import java.time.Instant

/** How the list is ordered, and what its section headings mean. */
enum class ContactSortMode(val label: String) {
    NAME("Name"),
    COMPANY("Company"),
    RECENT("Recent"),
}

private val COMBINING_MARKS = Regex("\\p{Mn}+")
private val NON_DIGITS = Regex("\\D+")
private const val SEARCH_RESULT_LIMIT = 300

/**
 * Case and accent folded.
 *
 * Typing "renee" has to find "Renée" and "jose" has to find "José": a contact
 * whose name you cannot spell exactly is precisely the one you are searching
 * for.
 */
fun foldSearchText(text: String): String =
    COMBINING_MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase()

/** A contact's searchable text, split by how strongly a hit in it counts. */
private class Haystack(contact: Contact, bookName: String?) {
    val name: String = foldSearchText(contact.name)

    /** Words of the name, so "lovelace" matches "Ada Lovelace" as a prefix. */
    val nameWords: List<String> = name.split(' ', ',').filter { it.isNotEmpty() }

    val secondary: List<String> = buildList {
        contact.nickname?.let { add(foldSearchText(it)) }
        contact.work.forEach { work ->
            add(foldSearchText(work.organization))
            work.title?.let { add(foldSearchText(it)) }
        }
    }.filter { it.isNotEmpty() }

    val channels: List<String> = buildList {
        contact.email?.let { add(foldSearchText(it)) }
        contact.emails.forEach { add(foldSearchText(it.value)) }
        contact.socials.forEach { add(foldSearchText("${it.platform} ${it.handle}")) }
    }.filter { it.isNotEmpty() }

    /** Phone numbers as digits only, so spacing and punctuation cannot hide one. */
    val phoneDigits: List<String> = contact.phones
        .map { NON_DIGITS.replace(it.value, "") }
        .filter { it.isNotEmpty() }

    val rest: List<String> = buildList {
        contact.pronouns?.let { add(foldSearchText(it)) }
        contact.notes?.let { add(foldSearchText(it)) }
        // The relationship sections are searchable too: "met at Brighton" is
        // exactly the kind of thing someone keeping a history reaches for.
        ContactProfileSerialization.searchText(contact.profile)
            .takeIf { it.isNotEmpty() }
            ?.let { add(foldSearchText(it)) }
        contact.address?.let { address ->
            add(
                foldSearchText(
                    listOfNotNull(
                        address.street1,
                        address.street2,
                        address.locality,
                        address.region,
                        address.postcode,
                        address.country,
                    ).joinToString(" ")
                )
            )
        }
        contact.phones.forEach { add(foldSearchText(it.value)) }
        bookName?.let { add(foldSearchText(it)) }
    }.filter { it.isNotEmpty() }

    /** Where a token was found, lowest first, or null if it was not. */
    fun scoreOf(token: String, tokenDigits: List<String>): Int? = when {
        name.startsWith(token) -> 0
        nameWords.any { it.startsWith(token) } -> 1
        name.contains(token) -> 2
        secondary.any { it.contains(token) } -> 3
        channels.any { it.contains(token) } -> 4
        tokenDigits.any { digits -> phoneDigits.any { it.contains(digits) } } -> 4
        rest.any { it.contains(token) } -> 5
        else -> null
    }
}

/**
 * Every contact matching a query, best match first.
 *
 * Each whitespace-separated word has to be found somewhere, rather than the
 * whole query having to appear as one run of characters: "ada engines" finds
 * Ada Lovelace at Analytical Engines, and "lovelace ada" finds her too, which
 * a single substring test over a joined haystack could not.
 *
 * Results are ranked by where the match landed — a name before an employer,
 * an employer before a note — because a list sorted alphabetically puts the
 * contact you typed the name of wherever their initial happens to fall.
 */
fun searchContacts(
    contacts: List<Contact>,
    rawQuery: String,
    addressBooks: List<AddressBook> = emptyList(),
): List<Contact> {
    val tokens = foldSearchText(rawQuery.trim()).split(' ').filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return contacts

    val tokenDigits = tokens.map { digitForms(it) }
    val bookNames = addressBooks.associate { it.id to it.name }

    val scored = contacts.mapNotNull { contact ->
        val haystack = Haystack(contact, bookNames[contact.addressBookId])
        var worst = 0
        for ((index, token) in tokens.withIndex()) {
            val score = haystack.scoreOf(token, tokenDigits[index]) ?: return@mapNotNull null
            if (score > worst) worst = score
        }
        contact to worst
    }

    return scored
        .sortedWith(
            compareBy<Pair<Contact, Int>> { it.second }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.first.displayName() }
        )
        .map { it.first }
        .take(SEARCH_RESULT_LIMIT)
}

/**
 * The digit runs a token could be a phone number written as.
 *
 * A number stored in full — "+44 7700 900123" — is searched for the way it is
 * written down locally, "07700 900123", so the national trunk zero has to be
 * allowed to fall away. Anything shorter than three digits is dropped: it
 * would match most numbers in the vault and tell you nothing.
 */
private fun digitForms(token: String): List<String> {
    val digits = NON_DIGITS.replace(token, "")
    if (digits.length < 3) return emptyList()
    val trimmed = digits.trimStart('0')
    return if (trimmed.length >= 3 && trimmed != digits) listOf(digits, trimmed) else listOf(digits)
}

/** A section of the list, under the heading the current sort gives it. */
data class ContactGroup(val label: String, val contacts: List<Contact>)

/** The name to show, and to sort on, for a card that never got one. */
fun Contact.displayName(): String = name.trim().ifEmpty { "Untitled" }

/** The first employer on the card, which is the one the list shows. */
fun Contact.companyName(): String? = work.firstOrNull()?.organization?.trim()?.takeIf { it.isNotEmpty() }

/**
 * Orders the list and cuts it into the sections the chosen sort implies.
 *
 * [now] is a parameter so the "Recent" buckets are testable rather than
 * depending on the clock at the moment the list is drawn.
 */
fun groupContacts(
    contacts: List<Contact>,
    mode: ContactSortMode,
    now: Instant = Instant.now(),
): List<ContactGroup> = when (mode) {
    ContactSortMode.NAME -> {
        val sorted = contacts.orderedByName { it.displayName() }
        sorted
            .groupBy { contact ->
                val initial = foldSearchText(contact.displayName()).firstOrNull()?.uppercaseChar() ?: '#'
                if (initial in 'A'..'Z') initial.toString() else "#"
            }
            .toList()
            // "#" collects everything that is not a letter, and belongs after
            // the letters rather than wherever its code point falls.
            .sortedWith(compareBy({ it.first == "#" }, { it.first }))
            .map { (label, group) -> ContactGroup(label, group) }
    }

    ContactSortMode.COMPANY -> {
        contacts
            .sortedWith(
                compareBy<Contact> { it.companyName() == null }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.companyName() ?: "" }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.displayName() }
            )
            .groupBy { it.companyName() ?: "No company" }
            .map { (label, group) -> ContactGroup(label, group) }
    }

    ContactSortMode.RECENT -> {
        val stamped = contacts.map { it to parseInstant(it.updatedAt ?: it.createdAt) }
        stamped
            .sortedWith(
                compareByDescending<Pair<Contact, Instant?>> { it.second ?: Instant.EPOCH }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.first.displayName() }
            )
            .groupBy { recencyBucket(it.second, now) }
            .toList()
            .sortedBy { RECENCY_ORDER.indexOf(it.first) }
            .map { (label, group) -> ContactGroup(label, group.map { it.first }) }
    }
}

private val RECENCY_ORDER = listOf("Today", "This week", "This month", "Earlier", "No date")

private fun recencyBucket(stamp: Instant?, now: Instant): String {
    if (stamp == null) return "No date"
    val seconds = now.epochSecond - stamp.epochSecond
    return when {
        seconds < 86_400 -> "Today"
        seconds < 7 * 86_400 -> "This week"
        seconds < 30 * 86_400 -> "This month"
        else -> "Earlier"
    }
}

private fun parseInstant(raw: String?): Instant? {
    if (raw.isNullOrBlank()) return null
    return runCatching { Instant.parse(raw) }.getOrNull()
}
