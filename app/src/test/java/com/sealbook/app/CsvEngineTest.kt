package com.sealbook.app

import com.sealbook.app.data.importer.CsvEngine
import com.sealbook.app.data.model.*
import org.junit.Assert.*
import org.junit.Test

class CsvEngineTest {

    @Test
    fun testParseCsvRows() {
        val csv = """
            Name,Email,"Notes, with comma"
            "Doe, John",john@example.com,"Line 1
            Line 2"
        """.trimIndent()

        val rows = CsvEngine.parseCsvRows(csv)
        assertEquals(2, rows.size)
        assertEquals(listOf("Name", "Email", "Notes, with comma"), rows[0])
        assertEquals("Doe, John", rows[1][0])
        assertEquals("john@example.com", rows[1][1])
        assertTrue(rows[1][2].contains("Line 1"))
    }

    @Test
    fun testParseCsvContacts() {
        val csv = """
            Name,Nickname,Pronouns,Email 1 (Home),Phone 1 (Mobile),Organization,Job Title,Notes
            Sarah Connor,Sare,she/her,sarah@resistance.org,+1-555-0100,Cyberdyne,Security,Defender
        """.trimIndent()

        val contacts = CsvEngine.parseCsvContacts(csv, "book-1")
        assertEquals(1, contacts.size)
        val c = contacts[0]
        assertEquals("Sarah Connor", c.name)
        assertEquals("Sare", c.nickname)
        assertEquals("she/her", c.pronouns)
        assertEquals("sarah@resistance.org", c.emails[0].value)
        assertEquals("+1-555-0100", c.phones[0].value)
        assertEquals("Cyberdyne", c.work[0].organization)
        assertEquals("Security", c.work[0].title)
        assertEquals("Defender", c.notes)
    }

    @Test
    fun testSerializeCsvContacts() {
        val contact = Contact(
            id = "c1",
            name = "Sarah Connor",
            nickname = "Sare",
            pronouns = "she/her",
            emails = listOf(ContactChannel(kind = ChannelKind.HOME, value = "sarah@resistance.org")),
            phones = listOf(ContactChannel(kind = ChannelKind.MOBILE, value = "+1-555-0100")),
            notes = "Note with, comma"
        )

        val csv = CsvEngine.serializeCsvContacts(listOf(contact), emptyList())
        // The column set matches the web client's, so a file from either restores
        // in the other.
        assertTrue(csv.startsWith("Name,Nickname,Pronouns,Avatar,Email (Home)"))
        assertTrue(csv.contains("Emails (JSON)"))
        assertTrue(csv.contains("Sarah Connor"))
        assertTrue(csv.contains("sarah@resistance.org"))
        assertTrue(csv.contains("\"Note with, comma\""))
    }

    @Test
    fun csvRoundTripKeepsEveryValueNotJustTheFirstOfEachKind() {
        val contact = Contact(
            id = "c2",
            name = "Ada Lovelace",
            emails = listOf(
                ContactChannel(kind = ChannelKind.HOME, value = "ada@home.example"),
                ContactChannel(kind = ChannelKind.WORK, value = "ada@work.example"),
                ContactChannel(kind = ChannelKind.CUSTOM, label = "Lab", value = "ada@lab.example"),
            ),
            phones = listOf(
                ContactChannel(kind = ChannelKind.MOBILE, value = "+441111111111"),
                ContactChannel(kind = ChannelKind.WORK, value = "+442222222222"),
            ),
            work = listOf(
                ContactWork(organization = "Analytical Engines", title = "Mathematician"),
                ContactWork(organization = "Royal Society", title = "Correspondent"),
            ),
            dates = listOf(
                ContactDate(kind = ContactDateKind.BIRTHDAY, date = "1815-12-10"),
                ContactDate(kind = ContactDateKind.CUSTOM, label = "First program", date = "1843-01-01"),
            ),
            socials = listOf(
                ContactSocial(platform = "GitHub", handle = "ada"),
                ContactSocial(platform = "Mastodon", handle = "@ada@example.social"),
            ),
            address = ContactAddress(street1 = "12 Nowhere St", street2 = "Flat 3", locality = "London"),
            notes = "Counts as one, with a comma",
            addressBookId = "book-9",
        )

        val csv = CsvEngine.serializeCsvContacts(listOf(contact), listOf(AddressBook(id = "book-9", name = "Science")))
        val parsed = CsvEngine.parseCsvContacts(csv, DEFAULT_ADDRESS_BOOK_ID)

        assertEquals(1, parsed.size)
        val back = parsed[0]
        assertEquals("Ada Lovelace", back.name)
        assertEquals(listOf("ada@home.example", "ada@work.example", "ada@lab.example"), back.emails.map { it.value })
        assertEquals(ChannelKind.CUSTOM, back.emails[2].kind)
        assertEquals("Lab", back.emails[2].label)
        assertEquals(listOf("+441111111111", "+442222222222"), back.phones.map { it.value })
        assertEquals(2, back.work.size)
        assertEquals("Royal Society", back.work[1].organization)
        assertEquals(2, back.dates.size)
        assertEquals(ContactDateKind.CUSTOM, back.dates[1].kind)
        assertEquals("First program", back.dates[1].label)
        assertEquals(2, back.socials.size)
        assertEquals("Flat 3", back.address?.street2)
        assertEquals("Counts as one, with a comma", back.notes)
        // The row carries its own address book, so it does not land in the default.
        assertEquals("book-9", back.addressBookId)
    }

    @Test
    fun aPhoneNumberSurvivesTheSpreadsheetFormulaGuard() {
        val contact = Contact(
            id = "c3",
            name = "Grace Hopper",
            phones = listOf(ContactChannel(kind = ChannelKind.MOBILE, value = "+15550100")),
        )
        val csv = CsvEngine.serializeCsvContacts(listOf(contact), emptyList())
        // Guarded on the way out, so a spreadsheet cannot execute it as a formula.
        assertTrue(csv.contains("'+15550100"))
        // And unguarded on the way back in.
        assertEquals("+15550100", CsvEngine.parseCsvContacts(csv, DEFAULT_ADDRESS_BOOK_ID)[0].phones[0].value)
    }

}
