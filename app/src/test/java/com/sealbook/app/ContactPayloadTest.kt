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
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreAddressBookDraft
import uniffi.sealbook_core.CoreChannelKind
import uniffi.sealbook_core.CoreContactAddress
import uniffi.sealbook_core.CoreContactChannel
import uniffi.sealbook_core.CoreContactDate
import uniffi.sealbook_core.CoreContactDateKind
import uniffi.sealbook_core.CoreContactDraft
import uniffi.sealbook_core.CoreContactProfile
import uniffi.sealbook_core.CoreContactSocial
import uniffi.sealbook_core.CoreContactWork
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreFoodPolarity
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.CoreProfileCareer
import uniffi.sealbook_core.CoreProfileCustom
import uniffi.sealbook_core.CoreProfileFood
import uniffi.sealbook_core.CoreProfileLifeEvent
import uniffi.sealbook_core.CoreProfilePerson
import uniffi.sealbook_core.CoreProfilePet
import uniffi.sealbook_core.CoreProfileRelationship
import uniffi.sealbook_core.addressBookKeys
import uniffi.sealbook_core.addressBookParse
import uniffi.sealbook_core.addressBookWrite
import uniffi.sealbook_core.contactKeys
import uniffi.sealbook_core.contactParse
import uniffi.sealbook_core.contactProfileKeys
import uniffi.sealbook_core.contactWrite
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
    private val now = "2026-10-28T12:00:00.000Z"

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).map { array.getString(it) }

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).map { array.getJSONObject(it) }

    private fun JSONObject.str(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.uint(key: String): UInt? =
        if (has(key) && !isNull(key)) getLong(key).toUInt() else null

    private fun channelOf(json: JSONObject) = CoreContactChannel(
        kind = CoreChannelKind.valueOf(json.getString("kind").uppercase()),
        label = json.str("label"),
        value = json.getString("value"),
    )

    private fun personOf(json: JSONObject) = CoreProfilePerson(
        name = json.getString("name"),
        relation = json.str("relation"),
        note = json.str("note"),
        contactId = json.str("contact_id"),
    )

    private fun profileOf(json: JSONObject) = CoreContactProfile(
        howWeMet = json.str("how_we_met"),
        interests = strings(json.optJSONArray("interests")),
        music = strings(json.optJSONArray("music")),
        food = objects(json.optJSONArray("food")).map {
            CoreProfileFood(
                polarity = CoreFoodPolarity.valueOf(it.getString("polarity").uppercase()),
                value = it.getString("value"),
                note = it.str("note"),
            )
        },
        pets = objects(json.optJSONArray("pets")).map {
            CoreProfilePet(name = it.getString("name"), species = it.str("species"), note = it.str("note"))
        },
        career = objects(json.optJSONArray("career")).map {
            CoreProfileCareer(
                organization = it.getString("organization"),
                title = it.str("title"),
                start = it.str("start"),
                end = it.str("end"),
                note = it.str("note"),
            )
        },
        relationships = objects(json.optJSONArray("relationships")).map {
            CoreProfileRelationship(
                name = it.getString("name"),
                kind = it.getString("kind"),
                start = it.str("start"),
                end = it.str("end"),
                current = it.getBoolean("current"),
                note = it.str("note"),
            )
        },
        timeline = objects(json.optJSONArray("timeline")).map {
            CoreProfileLifeEvent(title = it.getString("title"), date = it.str("date"), description = it.str("description"))
        },
        family = objects(json.optJSONArray("family")).map(::personOf),
        friends = objects(json.optJSONArray("friends")).map(::personOf),
        colleagues = objects(json.optJSONArray("colleagues")).map(::personOf),
        custom = objects(json.optJSONArray("custom")).map {
            CoreProfileCustom(title = it.getString("title"), text = it.getString("text"))
        },
        extra = json.getString("extra"),
    )

    /**
     * The fixture's draft, as the record core takes. Read field by field rather
     * than through a JSON mapper, because the point is that this app's idea of a
     * draft and the fixture's are the same one.
     */
    private fun draftOf(json: JSONObject) = CoreContactDraft(
        name = json.getString("name"),
        nickname = json.str("nickname"),
        pronouns = json.str("pronouns"),
        emails = objects(json.optJSONArray("emails")).map(::channelOf),
        phones = objects(json.optJSONArray("phones")).map(::channelOf),
        address = json.optJSONObject("address")?.let {
            CoreContactAddress(
                street1 = it.str("street1"),
                street2 = it.str("street2"),
                locality = it.str("locality"),
                region = it.str("region"),
                postcode = it.str("postcode"),
                country = it.str("country"),
            )
        },
        work = objects(json.optJSONArray("work")).map {
            CoreContactWork(organization = it.getString("organization"), title = it.str("title"))
        },
        dates = objects(json.optJSONArray("dates")).map {
            CoreContactDate(
                kind = CoreContactDateKind.valueOf(it.getString("kind").uppercase()),
                label = it.str("label"),
                date = it.getString("date"),
            )
        },
        socials = objects(json.optJSONArray("socials")).map {
            CoreContactSocial(platform = it.getString("platform"), handle = it.getString("handle"))
        },
        notes = json.str("notes"),
        avatar = json.str("avatar"),
        profile = json.optJSONObject("profile")?.let(::profileOf),
        attachments = objects(json.optJSONArray("attachments")).map {
            CoreNoteAttachment(
                id = it.getString("id"),
                filename = it.getString("filename"),
                mimeType = it.getString("mime_type"),
                byteSize = it.getLong("byte_size").toULong(),
                width = it.uint("width"),
                height = it.uint("height"),
                adk = it.getString("adk"),
                contentHash = it.getString("content_hash"),
                chunkSize = it.getLong("chunk_size").toUInt(),
                chunkCount = it.getLong("chunk_count").toUInt(),
                displayWidth = it.uint("display_width"),
                thumbnail = it.str("thumbnail"),
                extra = it.getString("extra"),
            )
        },
        addressBookId = json.getString("address_book_id"),
        archived = json.getBoolean("archived"),
        createdAt = json.str("created_at"),
        raw = json.str("raw"),
    )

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
    fun `every card has the one spelling the fixture holds`() {
        val writes = objects(fixture.getJSONArray("contact_writes"))
        assertTrue(writes.isNotEmpty())
        for (write in writes) {
            assertEquals(
                write.getString("case"),
                write.getString("payload"),
                contactWrite(draftOf(write.getJSONObject("draft")), now),
            )
        }
    }

    @Test
    fun `every card reads back as the record the fixture holds`() {
        for (parse in objects(fixture.getJSONArray("contact_parses"))) {
            val case = parse.getString("case")
            val expected = parse.getJSONObject("contact")
            val card = contactParse(parse.getString("id"), parse.getString("raw"))

            assertEquals(case, expected.getString("name"), card.name)
            assertEquals(case, expected.getString("display_name"), card.displayName)
            assertEquals(case, expected.str("nickname"), card.nickname)
            assertEquals(case, expected.str("pronouns"), card.pronouns)
            assertEquals(case, objects(expected.optJSONArray("emails")).map(::channelOf), card.emails)
            assertEquals(case, objects(expected.optJSONArray("phones")).map(::channelOf), card.phones)
            assertEquals(case, expected.optJSONObject("address")?.str("locality"), card.address?.locality)
            assertEquals(case, expected.optJSONArray("work")?.length() ?: 0, card.work.size)
            assertEquals(case, expected.optJSONArray("dates")?.length() ?: 0, card.dates.size)
            assertEquals(case, expected.optJSONArray("socials")?.length() ?: 0, card.socials.size)
            assertEquals(case, expected.str("notes"), card.notes)
            assertEquals(case, expected.str("avatar"), card.avatar)
            assertEquals(case, expected.optJSONArray("attachments")?.length() ?: 0, card.attachments.size)
            assertEquals(case, expected.getString("address_book_id"), card.addressBookId)
            assertEquals(case, expected.getBoolean("archived"), card.archived)
            assertEquals(case, expected.str("created_at"), card.createdAt)
            assertEquals(case, expected.str("updated_at"), card.updatedAt)
            assertEquals(case, expected.getBoolean("readable"), card.readable)
            assertEquals(case, expected.has("profile"), card.profile != null)
            expected.optJSONObject("profile")?.let { profile ->
                assertEquals(case, profileOf(profile), card.profile)
            }
        }
    }

    @Test
    fun `every address book has the one spelling and the one record the fixture holds`() {
        for (write in objects(fixture.getJSONArray("address_book_writes"))) {
            val draft = write.getJSONObject("draft")
            assertEquals(
                write.getString("case"),
                write.getString("payload"),
                addressBookWrite(CoreAddressBookDraft(name = draft.getString("name"), raw = draft.str("raw"))),
            )
        }
        for (parse in objects(fixture.getJSONArray("address_book_parses"))) {
            val expected = parse.getJSONObject("address_book")
            val book = addressBookParse(parse.getString("id"), parse.getString("raw"))
            val case = parse.getString("case")
            assertEquals(case, expected.getString("name"), book.name)
            assertEquals(case, expected.getBoolean("readable"), book.readable)
        }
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
    fun `an edit keeps a second address and a second note`() {
        val stored =
            """{"@type":"Card","name":{"full":"Ada"},"addresses":{"a1":{"locality":"London"},"a2":{"locality":"Paris"}},"notes":{"n1":{"note":"one"},"n2":{"note":"two"}}}"""
        val card = ContactSerialization.parseCard("c1", stored)
        val written = JSONObject(
            ContactSerialization.serializeCard(
                card.toDraft().copy(address = card.address?.copy(locality = "Leeds")),
            ),
        )
        assertEquals("Leeds", written.getJSONObject("addresses").getJSONObject("a1").getString("locality"))
        assertEquals("Paris", written.getJSONObject("addresses").getJSONObject("a2").getString("locality"))
        assertEquals("two", written.getJSONObject("notes").getJSONObject("n2").getString("note"))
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
