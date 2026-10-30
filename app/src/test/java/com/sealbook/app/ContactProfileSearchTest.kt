package com.sealbook.app

import com.sealbook.app.data.model.*
import com.sealbook.app.ui.contacts.searchContacts
import org.junit.Assert.*
import org.junit.Test

class ContactProfileSearchTest {

    private val books = listOf(AddressBook(id = DEFAULT_ADDRESS_BOOK_ID, name = "Default Address Book"))

    private val contact = withRaw(Contact(
        id = "obj-1",
        name = "Ada Lovelace",
        profile = ContactProfile(
            howWeMet = "Met at a conference in Brighton",
            pets = listOf(ContactPet(name = "Charles", species = "cat")),
        ),
    ))

    @Test
    fun aProfileDetailFindsTheContact() {
        assertEquals(
            listOf("obj-1"),
            searchContacts(listOf(contact), "Brighton", books).map { it.id },
        )
        assertEquals(
            listOf("obj-1"),
            searchContacts(listOf(contact), "Charles", books).map { it.id },
        )
    }

    @Test
    fun aContactWithoutAProfileIsStillSearchable() {
        val plain = withRaw(Contact(id = "obj-2", name = "Grace Hopper"))
        assertEquals(
            listOf("obj-2"),
            searchContacts(listOf(plain), "hopper", books).map { it.id },
        )
    }

    @Test
    fun anUnrelatedQueryStillMatchesNothing() {
        assertTrue(searchContacts(listOf(contact), "zzzz", books).isEmpty())
    }
}
