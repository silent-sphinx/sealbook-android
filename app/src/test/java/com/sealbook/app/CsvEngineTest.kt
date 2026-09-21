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
        assertTrue(csv.contains("Name,First Name,Last Name"))
        assertTrue(csv.contains("Sarah Connor"))
        assertTrue(csv.contains("sarah@resistance.org"))
        assertTrue(csv.contains("\"Note with, comma\""))
    }

}
