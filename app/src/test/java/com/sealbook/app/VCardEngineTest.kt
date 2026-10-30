package com.sealbook.app

import com.sealbook.app.data.importer.VCardEngine
import com.sealbook.app.data.model.*
import org.junit.Assert.*
import org.junit.Test

class VCardEngineTest {

    @Test
    fun testParseVCard() {
        val vcard = """
            BEGIN:VCARD
            VERSION:3.0
            FN:John Doe
            N:Doe;John;;;
            NICKNAME:Johnny
            X-PRONOUNS:he/him
            EMAIL;TYPE=INTERNET;TYPE=HOME:john@example.com
            TEL;TYPE=CELL:+1 555-0199
            ORG:Acme Inc
            TITLE:VP of Design
            BDAY:1985-11-20
            NOTE:Important contact
            END:VCARD
        """.trimIndent()

        val drafts = VCardEngine.parseVCard(vcard, "default-book")
        assertEquals(1, drafts.size)
        val d = drafts[0]
        assertEquals("John Doe", d.name)
        assertEquals("Johnny", d.nickname)
        assertEquals("he/him", d.pronouns)
        assertEquals(1, d.emails.size)
        assertEquals("john@example.com", d.emails[0].value)
        assertEquals(1, d.phones.size)
        assertEquals("+1 555-0199", d.phones[0].value)
        assertEquals("Acme Inc", d.work[0].organization)
        assertEquals("VP of Design", d.work[0].title)
        assertEquals("1985-11-20", d.dates[0].date)
        assertEquals("Important contact", d.notes)
    }

    @Test
    fun testSerializeVCard() {
        val contact = Contact(
            id = "c1",
            name = "Jane Roe",
            nickname = "Janey",
            pronouns = "she/they",
            emails = listOf(ContactChannel(kind = ChannelKind.WORK, value = "jane@work.com")),
            phones = listOf(ContactChannel(kind = ChannelKind.MOBILE, value = "+1234567890")),
            work = listOf(ContactWork(organization = "Tech Corp", title = "Architect")),
            notes = "Awesome collaborator."
        )

        val vcf = VCardEngine.serializeVCard(listOf(contact))
        assertTrue(vcf.contains("BEGIN:VCARD"))
        assertTrue(vcf.contains("FN:Jane Roe"))
        assertTrue(vcf.contains("NICKNAME:Janey"))
        assertTrue(vcf.contains("X-PRONOUNS:she/they"))
        assertTrue(vcf.contains("jane@work.com"))
        assertTrue(vcf.contains("+1234567890"))
        assertTrue(vcf.contains("Tech Corp"))
        assertTrue(vcf.contains("END:VCARD"))
    }

    @Test
    fun cardsWithNothingToNameThemByAreCounted() {
        val read = VCardEngine.importVCard(
            "BEGIN:VCARD\nNOTE:x\nEND:VCARD\nBEGIN:VCARD\nFN:Ada\nEND:VCARD",
            "book",
        )
        assertEquals(1, read.contacts.size)
        assertEquals(1, read.skipped)
    }
}
