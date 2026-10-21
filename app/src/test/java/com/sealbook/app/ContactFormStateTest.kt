package com.sealbook.app

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.contacts.ContactFormState
import org.junit.Assert.*
import org.junit.Test

class ContactFormStateTest {

    private val attachment = ContactAttachment(
        id = "att-1",
        filename = "photo.jpg",
        mimeType = "image/jpeg",
        byteSize = 1024,
        adk = "adk",
        contentHash = "hash",
        chunkSize = 1024,
        chunkCount = 1,
    )

    private fun stored(): Contact {
        val draft = ContactDraft(
            name = "Ada Lovelace",
            emails = listOf(ContactChannel(kind = ChannelKind.HOME, value = "ada@example.com")),
            attachments = listOf(attachment),
        )
        return ContactSerialization.parseCard("c1", ContactSerialization.serializeCard(draft))
    }

    @Test
    fun anEditKeepsTheContactsAttachments() {
        val form = ContactFormState(stored().toDraft())
        form.name = "Ada King"

        val saved = ContactSerialization.parseCard("c1", ContactSerialization.serializeCard(form.toDraft()))

        assertEquals("Ada King", saved.name)
        assertEquals(listOf("att-1"), saved.attachments.map { it.id })
    }

    @Test
    fun anUntouchedFormIsNotDirty() {
        val form = ContactFormState(stored().toDraft())
        assertFalse(form.isDirty)

        form.nickname = "Ada"
        assertTrue(form.isDirty)

        form.nickname = ""
        assertFalse(form.isDirty)
    }

    @Test
    fun theLivePhotoIsSavedRatherThanTheOneTheFormOpenedWith() {
        val form = ContactFormState(stored().toDraft())

        assertEquals("new-photo", form.toDraft(avatar = "new-photo").avatar)
        assertNull(form.toDraft(avatar = null).avatar)
    }

    @Test
    fun validationMatchesTheWebMessages() {
        val form = ContactFormState(ContactDraft())
        assertNotNull(form.validate())

        form.name = "Ada"
        assertNull(form.validate())

        form.notes = "x".repeat(ContactSerialization.MAX_CONTACT_NOTES_CHARS + 5)
        assertEquals(
            "Notes hold 8,192 characters. Shorten by 5, or move the rest to a note.",
            form.validate(),
        )
    }
}
