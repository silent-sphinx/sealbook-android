package com.sealbook.app

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_ID
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactChannel
import com.sealbook.app.data.model.ContactWork
import com.sealbook.app.ui.contacts.ContactSortMode
import com.sealbook.app.ui.contacts.groupContacts
import com.sealbook.app.ui.contacts.searchContacts
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

/**
 * What contact search has to find.
 *
 * Each case below used to miss: the screen folded every field into one string
 * and tested it for the query as a single substring, so a second word, an
 * accent or a formatted phone number was enough to hide a contact that was
 * sitting in the vault.
 */
class ContactSearchTest {

    private fun contact(
        id: String,
        name: String,
        emails: List<String> = emptyList(),
        phones: List<String> = emptyList(),
        organization: String? = null,
        notes: String? = null,
        updatedAt: String? = null,
        addressBookId: String = DEFAULT_ADDRESS_BOOK_ID,
    ) = withRaw(Contact(
        id = id,
        name = name,
        emails = emails.map { ContactChannel(value = it) },
        phones = phones.map { ContactChannel(value = it) },
        work = organization?.let { listOf(ContactWork(organization = it)) } ?: emptyList(),
        notes = notes,
        updatedAt = updatedAt,
        addressBookId = addressBookId,
    ))

    private val ada = contact(
        id = "ada",
        name = "Ada Lovelace",
        emails = listOf("ada@analytical.example"),
        phones = listOf("+44 7700 900123"),
        organization = "Analytical Engines",
    )
    private val rene = contact(id = "rene", name = "Renée Dupont", organization = "Bureau")
    private val grace = contact(id = "grace", name = "Grace Hopper", notes = "met at the Navy yard")
    private val people = listOf(ada, rene, grace)

    @Test
    fun everyWordHasToMatchButTheirOrderDoesNot() {
        assertEquals(listOf("ada"), searchContacts(people, "ada engines").map { it.id })
        assertEquals(listOf("ada"), searchContacts(people, "engines ada").map { it.id })
        assertEquals(emptyList<String>(), searchContacts(people, "ada hopper").map { it.id })
    }

    @Test
    fun accentsAreFolded() {
        assertEquals(listOf("rene"), searchContacts(people, "renee").map { it.id })
        assertEquals(listOf("rene"), searchContacts(people, "RENÉE dupont").map { it.id })
    }

    @Test
    fun phoneNumbersMatchIgnoringFormatting() {
        assertEquals(listOf("ada"), searchContacts(people, "7700900123").map { it.id })
        assertEquals(listOf("ada"), searchContacts(people, "(07700) 900-123").map { it.id })
    }

    @Test
    fun aSurnameMatchesAsAWordNotJustASubstring() {
        assertEquals(listOf("grace"), searchContacts(people, "hopper").map { it.id })
    }

    @Test
    fun notesAndEmailsAreSearchedToo() {
        assertEquals(listOf("grace"), searchContacts(people, "navy").map { it.id })
        assertEquals(listOf("ada"), searchContacts(people, "analytical.example").map { it.id })
    }

    @Test
    fun addressBookNamesAreSearched() {
        val books = listOf(AddressBook(id = "default", name = "Work"))
        val inWork = contact(id = "x", name = "Someone", addressBookId = "default")
        assertEquals(listOf("x"), searchContacts(listOf(inWork), "work", books).map { it.id })
    }

    @Test
    fun nameMatchesOutrankEmployerAndNoteMatches() {
        val engineer = contact(id = "engineer", name = "Blaise Pascal", organization = "Ada Systems")
        val mentioned = contact(id = "mentioned", name = "Zoe Quinn", notes = "introduced by Ada")
        val ranked = searchContacts(listOf(mentioned, engineer, ada), "ada").map { it.id }
        assertEquals(listOf("ada", "engineer", "mentioned"), ranked)
    }

    @Test
    fun aBlankQueryKeepsEveryContact() {
        assertEquals(people.map { it.id }, searchContacts(people, "   ").map { it.id })
    }

    @Test
    fun nameSectionsRunAToZWithTheNonLettersLast() {
        val numeric = contact(id = "num", name = "3M Reception")
        val groups = groupContacts(people + numeric, ContactSortMode.NAME)
        assertEquals(listOf("A", "G", "R", "#"), groups.map { it.label })
    }

    @Test
    fun companySectionsPutContactsWithoutOneLast() {
        val groups = groupContacts(people, ContactSortMode.COMPANY)
        assertEquals(listOf("Analytical Engines", "Bureau", "No company"), groups.map { it.label })
    }

    @Test
    fun recentSectionsBucketByAge() {
        val now = Instant.parse("2026-10-01T12:00:00Z")
        val today = contact(id = "today", name = "Today", updatedAt = "2026-10-01T09:00:00Z")
        val lastWeek = contact(id = "week", name = "Week", updatedAt = "2026-09-28T09:00:00Z")
        val old = contact(id = "old", name = "Old", updatedAt = "2024-01-01T09:00:00Z")
        val undated = contact(id = "none", name = "None")

        val groups = groupContacts(listOf(old, undated, lastWeek, today), ContactSortMode.RECENT, now)

        assertEquals(listOf("Today", "This week", "Earlier", "No date"), groups.map { it.label })
        assertEquals(listOf("today"), groups.first().contacts.map { it.id })
    }
}

/** The stored card behind a view, which is what core's search index reads. */
fun withRaw(contact: Contact): Contact = contact.copy(
    raw = ContactSerialization.serializeCard(
        ContactDraft(
            name = contact.name,
            nickname = contact.nickname,
            emails = contact.emails,
            phones = contact.phones,
            work = contact.work,
            notes = contact.notes,
            profile = contact.profile,
            addressBookId = contact.addressBookId,
        ),
    ),
)
