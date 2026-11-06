package com.sealbook.app

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.ADDRESS_BOOK_ID_PROP
import com.sealbook.app.data.model.CONTACT_ARCHIVED_PROP
import com.sealbook.app.data.model.CONTACT_PROFILE_PROP
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_ID
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_NAME
import com.sealbook.app.data.model.MAX_PROFILE_ENTRIES
import com.sealbook.app.data.model.MAX_PROFILE_TEXT_CHARS
import com.sealbook.app.data.model.UNNAMED_CONTACT_NAME
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.addressBookKeys
import uniffi.sealbook_core.contactKeys
import uniffi.sealbook_core.contactProfileKeys
import uniffi.sealbook_core.defaultAddressBookId

/**
 * The shared contact fixture, through the same core the CLI and the web client
 * run.
 *
 * Held to the same document as `sealbook-core/tests/contacts.rs` and
 * `sealbook-web/src/lib/contactParity.test.ts`. The payloads are pinned byte for
 * byte, which they can be because core writes them for every host and the clock
 * is the caller's, fixed here: this is the only layer with no server check
 * behind it, so a key or a value that differs here differs in the plaintext and
 * nothing but this test would say so.
 */
class ContactPayloadTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/contacts.json"))
    private val constants = fixture.getJSONObject("constants")

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).map { array.getString(it) }

    /**
     * The fixture's draft, as the record core takes. Read field by field rather
     * than through a JSON mapper, because the point is that this app's idea of a
     * draft and the fixture's are the same one.
     */
    @Test
    fun `the constants this app mirrors are core's`() {
        assertEquals(constants.getString("default_address_book_id"), DEFAULT_ADDRESS_BOOK_ID)
        assertEquals(defaultAddressBookId(), DEFAULT_ADDRESS_BOOK_ID)
        assertEquals(constants.getString("default_address_book_name"), DEFAULT_ADDRESS_BOOK_NAME)
        assertEquals(constants.getString("unnamed_contact_name"), UNNAMED_CONTACT_NAME)
        assertEquals(constants.getString("address_book_id_prop"), ADDRESS_BOOK_ID_PROP)
        assertEquals(constants.getString("archived_prop"), CONTACT_ARCHIVED_PROP)
        assertEquals(constants.getString("profile_prop"), CONTACT_PROFILE_PROP)
        assertEquals(constants.getInt("max_profile_text_chars"), MAX_PROFILE_TEXT_CHARS)
        assertEquals(constants.getInt("max_profile_entries"), MAX_PROFILE_ENTRIES)
    }

    @Test
    fun `the owned key sets are the union across every client`() {
        assertEquals(strings(constants.getJSONArray("contact_keys")), contactKeys())
        assertEquals(strings(constants.getJSONArray("address_book_keys")), addressBookKeys())
        assertEquals(strings(constants.getJSONArray("profile_keys")), contactProfileKeys())
    }

    @Test
    fun `a payload from a newer schema major is read but never written over`() {
        val refusals = fixture.getJSONArray("refusals")

        val future = """{"@type":"Card","version":"2.0","name":{"full":"future"}}"""
        val card = ContactSerialization.parseCard("c1", future)
        assertEquals("future", card.name)
        assertFalse(card.readable)
        assertEquals(
            refusals.getJSONObject(0).getString("error"),
            refusalOf { ContactSerialization.serializeCard(card.toDraft().copy(name = "edited")) },
        )

        assertEquals(
            refusals.getJSONObject(1).getString("error"),
            refusalOf {
                ContactSerialization.serializeAddressBook("edited", """{"version":"2.0","name":"future"}""")
            },
        )
    }

    private fun refusalOf(run: () -> Unit): String =
        try {
            run()
            "no refusal"
        } catch (_: CoreException.PayloadSchema) {
            "PayloadSchema"
        }

    /**
     * This app's own half of the agreement. Its editor shows no colleagues
     * section, and `sealbook:profile` is one owned key written whole, so a save
     * from the phone used to delete every colleague the web had recorded.
     */
    @Test
    fun `a save from this app keeps the colleagues it cannot show`() {
        val stored =
            """{"@type":"Card","name":{"full":"Ada"},"sealbook:profile":{"howWeMet":"School","colleagues":[{"name":"Charles"}],"hobbies":["looms"]}}"""
        val card = ContactSerialization.parseCard("c1", stored)
        assertEquals(listOf("Charles"), card.profile?.colleagues?.map { it.name })

        val written = JSONObject(ContactSerialization.serializeCard(card.toDraft().copy(name = "Ada King")))
        val profile = written.getJSONObject(CONTACT_PROFILE_PROP)
        assertEquals("Charles", profile.getJSONArray("colleagues").getJSONObject(0).getString("name"))
        assertEquals("looms", profile.getJSONArray("hobbies").getString(0))
    }

    @Test
    fun `every address and note reads, and an edit to one address keeps the others`() {
        val stored =
            """{"@type":"Card","name":{"full":"Ada"},"addresses":{"a1":{"locality":"London"},"a2":{"locality":"Paris"}},"notes":{"n1":{"note":"one"},"n2":{"note":"two"}}}"""
        val card = ContactSerialization.parseCard("c1", stored)
        assertEquals(listOf("London", "Paris"), card.addresses.map { it.locality })
        assertEquals("one\n\ntwo", card.notes)
        val edited = card.addresses.mapIndexed { i, a -> if (i == 0) a.copy(locality = "Leeds") else a }
        val written = JSONObject(ContactSerialization.serializeCard(card.toDraft().copy(addresses = edited)))
        assertEquals("Leeds", written.getJSONObject("addresses").getJSONObject("a1").getString("locality"))
        assertEquals("Paris", written.getJSONObject("addresses").getJSONObject("a2").getString("locality"))
        assertEquals("one\n\ntwo", written.getJSONObject("notes").getJSONObject("n1").getString("note"))
        assertFalse(written.getJSONObject("notes").has("n2"))
    }

    @Test
    fun `a nameless card is not named by being saved`() {
        val stored = """{"@type":"Card","emails":{"e1":{"address":"ada.lovelace@example.com"}}}"""
        val card = ContactSerialization.parseCard("c1", stored)
        assertEquals("ada lovelace", card.name)

        val unchanged = JSONObject(ContactSerialization.serializeCard(card.toDraft()))
        assertEquals("", unchanged.getJSONObject("name").getString("full"))
        val renamed = JSONObject(ContactSerialization.serializeCard(card.toDraft().copy(name = "Ada")))
        assertEquals("Ada", renamed.getJSONObject("name").getString("full"))
    }

    @Test
    fun `a malformed entry no longer takes the card down`() {
        val card = ContactSerialization.parseCard(
            "c1",
            """{"name":{"full":"M"},"emails":{"e1":"ada@example.com","e2":{"address":"ok@example.com"}}}""",
        )
        assertEquals(listOf("ok@example.com"), card.emails.map { it.value })
        assertNotNull(card.raw)
        assertNull(card.derivedName)
    }

    @Test
    fun `keys the editor does not show survive an edit`() {
        val raw = """{"name":{"full":"Ada"},"emails":{"e1":{"address":"a@b.c","pref":1}},""" +
            """"organizations":{"o1":{"name":"Acme","sortName":"ACME"}}}"""
        val card = ContactSerialization.parseCard("c1", raw)
        val edited = card.toDraft().copy(
            emails = card.emails.map { it.copy(value = "b@b.c") },
        )
        val written = JSONObject(ContactSerialization.serializeCard(edited))
        val email = written.getJSONObject("emails").getJSONObject("e1")
        assertEquals("b@b.c", email.getString("address"))
        assertEquals(1, email.getInt("pref"))
        assertEquals("ACME", written.getJSONObject("organizations").getJSONObject("o1").getString("sortName"))
    }
}
