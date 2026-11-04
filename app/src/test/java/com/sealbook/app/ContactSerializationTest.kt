package com.sealbook.app

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ContactSerializationTest {

    @Test
    fun testSerializeAndParseCard() {
        val draft = ContactDraft(
            name = "Alice Smith",
            nickname = "Ali",
            pronouns = "she/her",
            emails = listOf(
                ContactChannel(kind = ChannelKind.HOME, value = "alice@home.com"),
                ContactChannel(kind = ChannelKind.WORK, value = "alice@work.com")
            ),
            phones = listOf(
                ContactChannel(kind = ChannelKind.MOBILE, value = "+1234567890")
            ),
            addresses = listOf(
                ContactAddress(
                    street1 = "123 Main St",
                    locality = "Springfield",
                    region = "IL",
                    postcode = "62701",
                    country = "USA"
                ),
                ContactAddress(kind = ChannelKind.WORK, street1 = "1 Acme Way", locality = "Chicago"),
            ),
            work = listOf(
                ContactWork(organization = "Acme Corp", title = "Engineer")
            ),
            dates = listOf(
                ContactDate(kind = ContactDateKind.BIRTHDAY, date = "1990-05-15")
            ),
            socials = listOf(
                ContactSocial(platform = "x", handle = "@alicesmith")
            ),
            notes = "Met at developer conference.",
            avatar = "data:image/jpeg;base64,/9j/4AAQSkZJRg==",
            addressBookId = "test-book-id-123"
        )

        val json = ContactSerialization.serializeCard(draft)
        assertTrue(json.contains("\"Alice Smith\""))
        assertTrue(json.contains("test-book-id-123"))
        assertTrue(json.contains("she/her"))
        assertTrue(json.contains("data:image/jpeg;base64,/9j/4AAQSkZJRg=="))

        val parsed = ContactSerialization.parseCard("obj-1", json)
        assertEquals("obj-1", parsed.id)
        assertEquals("Alice Smith", parsed.name)
        assertEquals("Ali", parsed.nickname)
        assertEquals("she/her", parsed.pronouns)
        assertEquals("test-book-id-123", parsed.addressBookId)
        assertEquals(2, parsed.emails.size)
        assertEquals("alice@home.com", parsed.emails[0].value)
        assertEquals(1, parsed.phones.size)
        assertEquals("+1234567890", parsed.phones[0].value)
        assertEquals(listOf("123 Main St", "1 Acme Way"), parsed.addresses.map { it.street1 })
        assertEquals(ChannelKind.WORK, parsed.addresses[1].kind)
        assertEquals("Acme Corp", parsed.work[0].organization)
        assertEquals("Engineer", parsed.work[0].title)
        assertEquals(1, parsed.dates.size)
        assertEquals("1990-05-15", parsed.dates[0].date)
        assertEquals(1, parsed.socials.size)
        assertEquals("@alicesmith", parsed.socials[0].handle)
        assertEquals("Met at developer conference.", parsed.notes)
        assertEquals("data:image/jpeg;base64,/9j/4AAQSkZJRg==", parsed.avatar)
    }

    @Test
    fun testAddressBookSerialization() {
        val json = ContactSerialization.serializeAddressBook("Personal Contacts")
        val parsed = ContactSerialization.parseAddressBook("book-123", json)
        assertEquals("book-123", parsed.id)
        assertEquals("Personal Contacts", parsed.name)
    }

    @Test
    fun testParseCardSupportsLegacyNameShapes() {
        assertEquals(
            "Ada Lovelace",
            ContactSerialization.parseCard(
                "legacy-1",
                """{"@type":"Card","name":{"given":"Ada","family":"Lovelace"}}""",
            ).name,
        )
        assertEquals(
            "Grace Hopper",
            ContactSerialization.parseCard(
                "legacy-2",
                """{"@type":"Card","displayName":"Grace Hopper"}""",
            ).name,
        )
        assertEquals(
            "Katherine Johnson",
            ContactSerialization.parseCard(
                "legacy-3",
                """{"@type":"Card","name":{"components":[{"kind":"given","value":"Katherine"},{"kind":"surname","value":"Johnson"}]}}""",
            ).name,
        )
    }

    @Test
    fun testParseCardDerivesNameWhenStoredNameIsUntitled() {
        val parsed = ContactSerialization.parseCard(
            "untitled-1",
            """{"@type":"Card","name":{"full":"Untitled"},"emails":{"e1":{"address":"ada.lovelace@example.com"}}}""",
        )

        assertEquals("ada lovelace", parsed.name)
    }

    @Test
    fun testParseCardDoesNotUseOrganizationAsContactName() {
        val parsed = ContactSerialization.parseCard(
            "untitled-2",
            """{"@type":"Card","name":{"full":"Untitled"},"organizations":{"o1":{"name":"Work"}}}""",
        )

        assertEquals("Unnamed contact", parsed.name)
    }

    @Test
    fun testParseCardNormalizesWorkPlaceholderName() {
        val parsed = ContactSerialization.parseCard(
            "12345678-rest",
            """{"@type":"Card","name":{"full":"Work"},"organizations":{"o1":{"name":"Work"}}}""",
        )

        assertEquals("Unnamed contact", parsed.name)
    }

    @Test
    fun testNotesCapKeepsFullCardInSixteenKibBucket() {
        val draft = ContactDraft(
            name = "Jo Bell",
            nickname = "Jo",
            pronouns = "they/them",
            emails = listOf(ContactChannel(kind = ChannelKind.WORK, value = "jo@work.com")),
            phones = listOf(ContactChannel(kind = ChannelKind.MOBILE, value = "+1234567890")),
            addresses = listOf(
                ContactAddress(
                    street1 = "123 Main St",
                    locality = "Springfield",
                    region = "IL",
                    postcode = "62701",
                    country = "USA",
                ),
            ),
            work = listOf(ContactWork(organization = "Acme Corp", title = "Engineer")),
            dates = listOf(ContactDate(kind = ContactDateKind.BIRTHDAY, date = "1990-05-15")),
            socials = listOf(ContactSocial(platform = "x", handle = "@jobell")),
            notes = "x".repeat(ContactSerialization.MAX_CONTACT_NOTES_CHARS),
        )

        val encoded = ContactSerialization.serializeCard(draft).toByteArray(Charsets.UTF_8).size
        assertTrue("a full card at the notes cap should land in the 16 KiB bucket", encoded <= 16384)
    }

    @Test
    fun testArchiveFlagIsOmittedUntilSet() {
        val raw = ContactSerialization.serializeCard(
            ContactDraft(name = "Ada Lovelace", addressBookId = "book-work"),
        )
        assertFalse(JSONObject(raw).has(CONTACT_ARCHIVED_PROP))
        assertFalse(ContactSerialization.parseCard("c1", raw).archived)
    }

    @Test
    fun testArchiveFlagRoundTripsKeepingTheBook() {
        val raw = ContactSerialization.serializeCard(
            ContactDraft(name = "Ada Lovelace", addressBookId = "book-work", archived = true),
        )
        assertTrue(JSONObject(raw).getBoolean(CONTACT_ARCHIVED_PROP))

        val parsed = ContactSerialization.parseCard("c1", raw)
        assertTrue(parsed.archived)
        assertEquals("book-work", parsed.addressBookId)
        // The edit form writes this draft back, so losing it here would restore
        // the contact on the next ordinary save.
        assertTrue(parsed.toDraft().archived)
    }

    @Test
    fun testRestoringDropsTheArchiveFlagFromThePayload() {
        val archived = ContactSerialization.serializeCard(
            ContactDraft(name = "Ada Lovelace", addressBookId = "book-work", archived = true),
        )
        val restored = ContactSerialization.serializeCard(
            ContactSerialization.parseCard("c1", archived).toDraft().copy(archived = false),
        )
        assertFalse(JSONObject(restored).has(CONTACT_ARCHIVED_PROP))
        assertFalse(ContactSerialization.parseCard("c1", restored).archived)
    }

    @Test
    fun testNonBooleanArchiveValueReadsAsNotArchived() {
        val raw = JSONObject()
            .put("@type", "Card")
            .put("name", JSONObject().put("full", "Ada Lovelace"))
            .put(CONTACT_ARCHIVED_PROP, "yes")
            .toString()
        assertFalse(ContactSerialization.parseCard("c1", raw).archived)
    }

    @Test
    fun anAddressBookRenameKeepsArchived() {
        val stored = """{"@type":"AddressBook","version":"1.0","name":"Old","archived":true}"""
        val renamed = ContactSerialization.serializeAddressBook("New", stored)
        assertTrue(ContactSerialization.parseAddressBook("b1", renamed).archived)
    }
}
