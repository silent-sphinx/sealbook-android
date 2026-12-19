package com.sealbook.app

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.contact.ImportHeld
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactChannel
import com.sealbook.app.data.model.ContactDraft
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which imported cards a book already holds, with core deciding for real. */
class ImportHeldTest {

    private fun draft(name: String, email: String = "", book: String = "personal") = ContactDraft(
        name = name,
        emails = if (email.isBlank()) emptyList() else listOf(ContactChannel(value = email)),
        phones = emptyList(),
        addressBookId = book,
    )

    private fun held(id: String, draft: ContactDraft): Contact =
        ContactSerialization.parseCard(id, ContactSerialization.serializeCard(draft))

    @Test
    fun a_file_imported_twice_adds_nothing_the_second_time() {
        val file = listOf(draft("Ada Lovelace", "ada@example.com"), draft("Charles", "charles@example.com"))
        val first = ImportHeld.split(file, emptyList(), "personal")
        assertEquals(2, first.kept.size)
        assertEquals(0, first.held)

        val stored = file.mapIndexed { at, card -> held("card-$at", card) }
        val second = ImportHeld.split(file, stored, "personal")
        assertEquals(0, second.kept.size)
        assertEquals(2, second.held)
    }

    @Test
    fun only_the_cards_a_file_shares_with_the_target_book_are_left_out() {
        val stored = listOf(held("a", draft("Ada", "ada@example.com", book = "personal")))
        val file = listOf(draft("Ada", "ada@example.com"), draft("Bea", "bea@example.com"))

        val sameBook = ImportHeld.split(file, stored, "personal")
        assertEquals(listOf("Bea"), sameBook.kept.map { it.name })
        assertEquals(1, sameBook.held)

        val otherBook = ImportHeld.split(file, stored, "work")
        assertEquals(2, otherBook.kept.size)
        assertEquals(0, otherBook.held)
    }

    @Test
    fun a_name_shared_with_a_different_address_is_still_imported() {
        val stored = listOf(held("a", draft("Ada", "ada@example.com")))
        val result = ImportHeld.split(listOf(draft("Ada", "someone-else@example.com")), stored, "personal")
        assertEquals(1, result.kept.size)
        assertEquals(0, result.held)
    }
}
