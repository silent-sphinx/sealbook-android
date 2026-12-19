package com.sealbook.app.data.contact

import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.resolveAddressBookId
import uniffi.sealbook_core.contactImportMatches
import uniffi.sealbook_core.contactParse

/**
 * Which cards of a contacts file an address book already holds.
 *
 * Core decides what counts as held, so both apps agree, and a second import of
 * one file adds nothing. Only the target book is looked at: importing into
 * another book is meant to put the people there.
 */
object ImportHeld {
    class Split(val kept: List<ContactDraft>, val held: Int)

    fun split(drafts: List<ContactDraft>, contacts: List<Contact>, bookId: String): Split {
        val book = resolveAddressBookId(bookId)
        val existing = contacts
            .filter { it.readable && resolveAddressBookId(it.addressBookId) == book }
            .map { contactParse(it.id, it.raw) }
        val matched = contactImportMatches(existing, drafts.map(ContactSerialization::coreDraftOf))
            .map { it.toInt() }
            .toSet()
        return Split(drafts.filterIndexed { at, _ -> at !in matched }, matched.size)
    }
}
