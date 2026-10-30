package com.sealbook.app.data.importer

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import uniffi.sealbook_core.CoreAddressBook
import uniffi.sealbook_core.csvParse
import uniffi.sealbook_core.csvWrite

/** CSV reading and writing, both done by core. */
object CsvEngine {

    fun parseCsvContacts(text: String, targetAddressBookId: String): List<ContactDraft> =
        csvParse(text, targetAddressBookId).map(ContactSerialization::draftOfCore)

    fun serializeCsvContacts(contacts: List<Contact>, addressBooks: List<AddressBook>): String =
        csvWrite(
            contacts.map { ContactSerialization.coreDraftOf(it.toDraft().copy(derivedName = null)) },
            addressBooks.map { CoreAddressBook(id = it.id, name = it.name, readable = true, raw = it.raw) },
        )
}
