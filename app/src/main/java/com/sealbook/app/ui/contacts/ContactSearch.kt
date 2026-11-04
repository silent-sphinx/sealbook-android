package com.sealbook.app.ui.contacts

import uniffi.sealbook_core.ContactSearchIndex
import uniffi.sealbook_core.CoreBookName
import uniffi.sealbook_core.CoreContactSource
import com.sealbook.app.data.orderedByName
import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.UNNAMED_CONTACT_NAME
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

/**
 * Every contact matching a query, best match first, ranked by core.
 *
 * Each whitespace-separated word has to be found somewhere on the card, and a
 * hit in a name outranks one in an employer, which outranks one in a note.
 */
fun searchContacts(
    contacts: List<Contact>,
    rawQuery: String,
    addressBooks: List<AddressBook> = emptyList(),
): List<Contact> {
    if (rawQuery.isBlank()) return contacts
    val byId = contacts.associateBy { it.id }
    val ids = ContactSearchIndex(
        contacts.map { CoreContactSource(it.id, it.raw) },
        addressBooks.map { CoreBookName(it.id, it.name) },
    ).use { it.search(rawQuery) }
    return ids.mapNotNull { byId[it] }.take(SEARCH_RESULT_LIMIT)
}

/** A section of the list, under the heading the current sort gives it. */
data class ContactGroup(val label: String, val contacts: List<Contact>)

/** The name to show, and to sort on, for a card that never got one. */
fun Contact.displayName(): String = name.trim().ifEmpty { UNNAMED_CONTACT_NAME }

/** The first employer on the card, which is the one the list shows. */
fun Contact.companyName(): String? = work.firstOrNull { it.isOngoing }?.organization?.trim()?.takeIf { it.isNotEmpty() }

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
