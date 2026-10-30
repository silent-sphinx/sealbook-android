package com.sealbook.app.data.importer

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import uniffi.sealbook_core.vcardImport
import uniffi.sealbook_core.vcardWrite

/** vCard reading and writing, both done by core. */
object VCardEngine {

    fun importVCard(text: String, targetAddressBookId: String): ContactImport {
        val read = vcardImport(text, targetAddressBookId)
        return ContactImport(read.contacts.map(ContactSerialization::draftOfCore), read.skipped.size)
    }

    fun parseVCard(text: String, targetAddressBookId: String): List<ContactDraft> =
        importVCard(text, targetAddressBookId).contacts

    fun serializeVCard(contacts: List<Contact>): String =
        vcardWrite(contacts.map { ContactSerialization.coreDraftOf(it.toDraft().copy(derivedName = null)) })
}
