package com.sealbook.app.data.importer

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import uniffi.sealbook_core.vcardParse
import uniffi.sealbook_core.vcardWrite

/** vCard reading and writing, both done by core. */
object VCardEngine {

    fun parseVCard(text: String, targetAddressBookId: String): List<ContactDraft> =
        vcardParse(text, targetAddressBookId).map(ContactSerialization::draftOfCore)

    fun serializeVCard(contacts: List<Contact>): String =
        vcardWrite(contacts.map { ContactSerialization.coreDraftOf(it.toDraft().copy(derivedName = null)) })
}
