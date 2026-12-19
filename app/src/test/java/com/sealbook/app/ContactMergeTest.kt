package com.sealbook.app

import com.sealbook.app.data.contact.ContactMerge
import com.sealbook.app.data.model.ContactChannel
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.ContactPerson
import com.sealbook.app.data.model.ContactProfile
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.contact.ContactSerialization
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreChatConversationDraft
import uniffi.sealbook_core.CoreChatParticipant
import uniffi.sealbook_core.CoreChatSource
import uniffi.sealbook_core.chatConversationParse
import uniffi.sealbook_core.chatConversationWrite

/** What a merge writes, with core doing the joining and the repointing for real. */
class ContactMergeTest {

    private val now = "2026-12-01T10:00:00Z"
    private val chatType = "application/sealbook.chat+json"

    private fun card(
        id: String,
        name: String,
        email: String = "",
        friends: List<String> = emptyList(),
    ) = VaultObject(
        id,
        JSCONTACT_CONTENT_TYPE,
        ContactSerialization.serializeCard(
            ContactDraft(
                name = name,
                emails = if (email.isBlank()) emptyList() else listOf(ContactChannel(value = email)),
                phones = emptyList(),
                profile = friends.takeIf { it.isNotEmpty() }?.let { ids ->
                    ContactProfile(friends = ids.map { ContactPerson(name = "linked $it", contactId = it) })
                },
            ),
        ),
    )

    private fun chat(id: String, links: List<String?>) = VaultObject(
        id,
        chatType,
        chatConversationWrite(
            CoreChatConversationDraft(
                title = "Chat",
                color = null,
                source = CoreChatSource(format = "test", key = "k", importedAt = emptyList()),
                timeZone = null,
                platform = null,
                collectionId = "",
                participants = links.mapIndexed { at, link ->
                    CoreChatParticipant(
                        id = "p$at",
                        name = "Person $at",
                        alias = null,
                        addresses = emptyList(),
                        contactId = link,
                        isSelf = false,
                        extra = null,
                    )
                },
                messageCount = 0u,
                mediaCount = 0u,
                firstAt = null,
                lastAt = null,
                lastPreview = null,
                raw = null,
            ),
            now,
        ),
    )

    private fun friendsOf(payload: String): List<String?> =
        uniffi.sealbook_core.contactParse("x", payload).profile!!.friends.map { it.contactId }

    @Test
    fun `a merge writes the joined card then what pointed at the other, and trashes the other`() {
        val objects = listOf(
            card("keep", "Ada Lovelace", email = "ada@example.com"),
            card("drop", "A. Lovelace", email = "ADA@example.com"),
            card("third", "Third", friends = listOf("drop", "keep", "other")),
            card("bystander", "Bystander", friends = listOf("other")),
            chat("chat", listOf("drop", null)),
            chat("elsewhere", listOf("other")),
        )

        val writes = ContactMerge.writes(objects, "keep", "drop", now)

        assertEquals(listOf("keep", "third", "chat", "drop"), writes.map { it.id })
        val joined = uniffi.sealbook_core.contactParse("keep", writes[0].payload)
        assertEquals("Ada Lovelace", joined.name)
        assertEquals("the same address is kept once", 1, joined.emails.size)
        assertEquals("the person is linked once, to the kept card", listOf("keep", "other"), friendsOf(writes[1].payload))
        assertEquals(
            listOf("keep", null),
            chatConversationParse("chat", writes[2].payload).participants.map { it.contactId },
        )
        assertFalse(writes[2].tombstone)
        assertEquals(chatType, writes[2].contentType)
        assertTrue(JSONObject(writes[3].payload).keys().asSequence().any { it.endsWith("trashedAt") })
        assertFalse("the card goes to the trash, not away", writes[3].tombstone)
    }

    @Test
    fun `a merge between cards nothing else links to is the joined card and the trash`() {
        val writes = ContactMerge.writes(
            listOf(card("keep", "Ada"), card("drop", "Ada B")),
            "keep",
            "drop",
            now,
        )
        assertEquals(listOf("keep", "drop"), writes.map { it.id })
    }

    @Test
    fun `a merge that cannot be made writes nothing`() {
        val objects = listOf(card("keep", "Ada"), card("drop", "Ada B"))

        assertThrows(IllegalArgumentException::class.java) { ContactMerge.writes(objects, "keep", "keep", now) }
        assertThrows(IllegalArgumentException::class.java) { ContactMerge.writes(objects, "keep", "gone", now) }
        assertThrows(IllegalArgumentException::class.java) { ContactMerge.writes(objects, "gone", "drop", now) }
        val notACard = objects + VaultObject("note", "application/sealbook.note+json", """{"@type":"Note","version":"1.0","title":"n"}""")
        assertThrows(IllegalArgumentException::class.java) { ContactMerge.writes(notACard, "keep", "note", now) }
    }
}
