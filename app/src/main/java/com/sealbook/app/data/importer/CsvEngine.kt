package com.sealbook.app.data.importer

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import uniffi.sealbook_core.CoreAddressBook
import uniffi.sealbook_core.csvImport
import uniffi.sealbook_core.csvWrite

/** CSV reading and writing, both done by core. */
object CsvEngine {

    fun importCsvContacts(text: String, targetAddressBookId: String): ContactImport {
        val read = csvImport(text, targetAddressBookId)
        return ContactImport(read.contacts.map(ContactSerialization::draftOfCore), read.skipped.size)
    }

    fun parseCsvContacts(text: String, targetAddressBookId: String): List<ContactDraft> =
        importCsvContacts(text, targetAddressBookId).contacts

    fun serializeCsvContacts(contacts: List<Contact>, addressBooks: List<AddressBook>): String =
        csvWrite(
            contacts.map { ContactSerialization.coreDraftOf(it.toDraft().copy(derivedName = null)) },
            addressBooks.map { CoreAddressBook(id = it.id, name = it.name, archived = it.archived, hideFromAll = it.hideFromAll, color = null, trashedAt = null, createdAt = null, updatedAt = null, readable = true, raw = it.raw) },
        )
}
