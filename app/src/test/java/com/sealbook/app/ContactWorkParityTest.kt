package com.sealbook.app

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.importer.ImportExportManager
import com.sealbook.app.data.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Parity with the web client on the parts of a contact the app used to drop.
 *
 * Each of these was a silent loss: the contact kept its data in the vault, the app
 * showed less of it, and saving an edit wrote the reduced version back.
 */
class ContactWorkParityTest {

    @Test
    fun everyWorkplaceSurvivesARoundTrip() {
        val draft = ContactDraft(
            name = "Ada Lovelace",
            work = listOf(
                ContactWork(organization = "Analytical Engines", title = "Mathematician"),
                ContactWork(organization = "Royal Society", title = "Correspondent"),
                ContactWork(organization = "Somerset House", title = null),
            ),
        )

        val parsed = ContactSerialization.parseCard("obj-1", ContactSerialization.serializeCard(draft))

        assertEquals(3, parsed.work.size)
        assertEquals(
            listOf("Analytical Engines", "Royal Society", "Somerset House"),
            parsed.work.map { it.organization },
        )
        assertEquals(
            listOf("Mathematician", "Correspondent", null),
            parsed.work.map { it.title },
        )
    }

    @Test
    fun workplaceDatesAndNoteSurviveARoundTrip() {
        val draft = ContactDraft(
            name = "Ada Lovelace",
            work = listOf(
                ContactWork(organization = "Analytical Engines", title = "Mathematician", start = "1842-07", current = true),
                ContactWork(organization = "Royal Society", start = "1830", end = "1835", note = "Correspondence only"),
            ),
        )

        val parsed = ContactSerialization.parseCard("obj-5", ContactSerialization.serializeCard(draft))

        val (now, then) = parsed.work
        assertEquals("1842-07", now.start)
        assertTrue(now.current)
        assertTrue(now.isOngoing)
        assertEquals("1830", then.start)
        assertEquals("1835", then.end)
        assertEquals("Correspondence only", then.note)
        assertFalse(then.current)
        assertFalse(then.isOngoing)
    }

    @Test
    fun anEndDateSetAlongsideCurrentIsDropped() {
        val draft = ContactDraft(
            name = "Ada Lovelace",
            work = listOf(ContactWork(organization = "Analytical Engines", start = "1842", end = "1843", current = true)),
        )

        val parsed = ContactSerialization.parseCard("obj-6", ContactSerialization.serializeCard(draft))

        assertNull(parsed.work.single().end)
        assertTrue(parsed.work.single().current)
    }

    @Test
    fun addressDatesSurviveARoundTrip() {
        val draft = ContactDraft(
            name = "Ada Lovelace",
            addresses = listOf(
                ContactAddress(street1 = "12 St James's Square", locality = "London", start = "1835", current = true),
                ContactAddress(street1 = "Ockham Park", locality = "Surrey", start = "1835", end = "1846-05"),
            ),
        )

        val parsed = ContactSerialization.parseCard("obj-7", ContactSerialization.serializeCard(draft))

        assertEquals(listOf(true, false), parsed.addresses.map { it.isOngoing })
        assertEquals("1846-05", parsed.addresses[1].end)
        assertEquals("1835", parsed.addresses[0].start)
    }

    @Test
    fun aCareerRowFromAnOlderClientReadsAsAWorkplace() {
        val card = """{"@type":"Card","version":"1.0","name":{"full":"Grace Hopper"},
            "sealbook:profile":{"career":[{"organization":"Harvard","title":"Programmer","start":"1944","end":"1949"}]}}"""

        val parsed = ContactSerialization.parseCard("obj-8", card)

        val job = parsed.work.single()
        assertEquals("Harvard", job.organization)
        assertEquals("1949", job.end)
        assertFalse(job.isOngoing)
    }

    @Test
    fun twoTitlesAtOneOrganizationAreBothKept() {
        val draft = ContactDraft(
            name = "Grace Hopper",
            work = listOf(
                ContactWork(organization = "US Navy", title = "Rear Admiral"),
                ContactWork(organization = "US Navy", title = "Programmer"),
            ),
        )

        val json = ContactSerialization.serializeCard(draft)
        // One organization entry per row, as core writes them. Sharing an entry
        // between rows lost an organization row that had no title of its own.
        val root = JSONObject(json)
        assertEquals(2, root.getJSONObject("organizations").length())
        assertEquals(2, root.getJSONObject("titles").length())

        val parsed = ContactSerialization.parseCard("obj-2", json)
        assertEquals(2, parsed.work.size)
        assertTrue(parsed.work.all { it.organization == "US Navy" })
        assertEquals(setOf("Rear Admiral", "Programmer"), parsed.work.mapNotNull { it.title }.toSet())
    }

    @Test
    fun aCardWithNoNameStillParsesToAContact() {
        val card = """{"@type":"Card","version":"1.0","emails":{"e1":{"address":"nobody@example.com"}}}"""
        val parsed = ContactSerialization.parseCard("obj-3", card)
        assertEquals("nobody@example.com", parsed.email)
        assertTrue("a nameless card should still carry its email", parsed.emails.isNotEmpty())
    }

    @Test
    fun jsonExportUsesTheSameEnvelopeAndCasingAsTheWebClient() {
        val contact = Contact(
            id = "obj-4",
            name = "Alan Turing",
            emails = listOf(ContactChannel(kind = ChannelKind.WORK, value = "alan@example.com")),
            phones = listOf(ContactChannel(kind = ChannelKind.MOBILE, value = "+441234567890")),
            dates = listOf(ContactDate(kind = ContactDateKind.BIRTHDAY, date = "1912-06-23")),
            addressBookId = DEFAULT_ADDRESS_BOOK_ID,
        )
        val books = listOf(AddressBook(id = DEFAULT_ADDRESS_BOOK_ID, name = DEFAULT_ADDRESS_BOOK_NAME))

        val export = ImportExportManager.generateExportData("json", listOf(contact), books)
        assertTrue(export.filename.startsWith("sealbook-contacts-backup-"))

        val root = JSONObject(export.data)
        assertEquals("1.0", root.getString("version"))
        assertTrue(root.has("exportedAt"))
        assertEquals(1, root.getJSONArray("addressBooks").length())
        val exported = root.getJSONArray("contacts").getJSONObject(0)
        // Lowercase, because that is what the web client's model uses; the enum
        // name would have imported there as an unrecognised type.
        assertEquals("work", exported.getJSONArray("emails").getJSONObject(0).getString("kind"))
        assertEquals("mobile", exported.getJSONArray("phones").getJSONObject(0).getString("kind"))
        assertEquals("birthday", exported.getJSONArray("dates").getJSONObject(0).getString("kind"))

        // And it comes back in through this app's own importer.
        val reimported = ImportExportManager.parseImportContent(
            "sealbook-contacts-backup-2026-01-01.json",
            export.data,
            DEFAULT_ADDRESS_BOOK_ID,
        )
        assertEquals("JSON", reimported.format)
        assertEquals(1, reimported.contacts.size)
        assertEquals("Alan Turing", reimported.contacts[0].name)
        assertEquals(ChannelKind.WORK, reimported.contacts[0].emails[0].kind)
        assertEquals(ContactDateKind.BIRTHDAY, reimported.contacts[0].dates[0].kind)
    }

    @Test
    fun aCustomDateSurvivesAVCardRoundTrip() {
        val contact = Contact(
            id = "obj-5",
            name = "Katherine Johnson",
            dates = listOf(
                ContactDate(kind = ContactDateKind.BIRTHDAY, date = "1918-08-26"),
                ContactDate(kind = ContactDateKind.CUSTOM, label = "Graduation", date = "1937-06-01"),
            ),
        )

        val vcf = com.sealbook.app.data.importer.VCardEngine.serializeVCard(listOf(contact))
        // The property the web client uses, so a custom date is not read back as a
        // wedding anniversary with its label thrown away.
        assertTrue(vcf.contains("X-DATE;LABEL=Graduation:1937-06-01"))

        val back = com.sealbook.app.data.importer.VCardEngine.parseVCard(vcf, DEFAULT_ADDRESS_BOOK_ID)
        assertEquals(1, back.size)
        val dates = back[0].dates
        assertEquals(2, dates.size)
        assertEquals(ContactDateKind.BIRTHDAY, dates[0].kind)
        val custom = dates.first { it.kind == ContactDateKind.CUSTOM }
        assertEquals("Graduation", custom.label)
        assertEquals("1937-06-01", custom.date)
    }
}
