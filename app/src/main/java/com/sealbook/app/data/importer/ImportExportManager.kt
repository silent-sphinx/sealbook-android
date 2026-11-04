package com.sealbook.app.data.importer

import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.*
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.contactsImport
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

data class ImportResult(
    val format: String,
    val contacts: List<ContactDraft>,
    /** Cards or rows the file held that had no name, email or phone number. */
    val skipped: Int = 0,
)

data class ContactImport(val contacts: List<ContactDraft>, val skipped: Int)

data class ExportResult(
    val filename: String,
    val mimeType: String,
    val data: String
)

object ImportExportManager {
    const val MAX_IMPORT_BYTES = 5 * 1024 * 1024

    fun parseImportContent(
        filename: String,
        content: String,
        targetAddressBookId: String
    ): ImportResult {
        val file = try {
            contactsImport(filename, content, targetAddressBookId)
        } catch (e: CoreException.Malformed) {
            throw IllegalArgumentException(e.detail)
        }
        return ImportResult(
            file.format,
            file.contacts.map(ContactSerialization::draftOfCore),
            file.skipped.size,
        )
    }

    fun generateExportData(
        format: String,
        contacts: List<Contact>,
        addressBooks: List<AddressBook>
    ): ExportResult {
        val today = LocalDate.now().toString()
        return when (format.lowercase()) {
            "vcf", "vcard" -> {
                val data = VCardEngine.serializeVCard(contacts)
                ExportResult(
                    filename = "sealbook-contacts-$today.vcf",
                    mimeType = "text/vcard",
                    data = data
                )
            }
            "csv" -> {
                val data = CsvEngine.serializeCsvContacts(contacts, addressBooks)
                ExportResult(
                    filename = "sealbook-contacts-$today.csv",
                    mimeType = "text/csv",
                    data = data
                )
            }
            else -> {
                // JSON format
                val arr = JSONArray()
                for (c in contacts) {
                    val jo = JSONObject().apply {
                        put("name", c.name)
                        if (!c.nickname.isNullOrBlank()) put("nickname", c.nickname)
                        if (!c.pronouns.isNullOrBlank()) put("pronouns", c.pronouns)
                        put("addressBookId", c.addressBookId)
                        if (!c.notes.isNullOrBlank()) put("notes", c.notes)
                        if (!c.avatar.isNullOrBlank()) put("avatar", c.avatar)

                        val emArr = JSONArray()
                        for (e in c.emails) {
                            if (e.value.isNotBlank()) {
                                emArr.put(JSONObject().apply {
                                    put("kind", e.kind.name.lowercase())
                                    put("value", e.value)
                                    if (!e.label.isNullOrBlank()) put("label", e.label)
                                })
                            }
                        }
                        if (emArr.length() > 0) put("emails", emArr)

                        val phArr = JSONArray()
                        for (p in c.phones) {
                            if (p.value.isNotBlank()) {
                                phArr.put(JSONObject().apply {
                                    put("kind", p.kind.name.lowercase())
                                    put("value", p.value)
                                    if (!p.label.isNullOrBlank()) put("label", p.label)
                                })
                            }
                        }
                        if (phArr.length() > 0) put("phones", phArr)

                        val adArr = JSONArray()
                        for (a in c.addresses) {
                            if (a.lines.isEmpty()) continue
                            adArr.put(JSONObject().apply {
                                put("kind", a.kind.name.lowercase())
                                if (!a.label.isNullOrBlank()) put("label", a.label)
                                if (!a.street1.isNullOrBlank()) put("street1", a.street1)
                                if (!a.street2.isNullOrBlank()) put("street2", a.street2)
                                if (!a.locality.isNullOrBlank()) put("locality", a.locality)
                                if (!a.region.isNullOrBlank()) put("region", a.region)
                                if (!a.postcode.isNullOrBlank()) put("postcode", a.postcode)
                                if (!a.country.isNullOrBlank()) put("country", a.country)
                                if (!a.start.isNullOrBlank()) put("start", a.start)
                                if (!a.end.isNullOrBlank() && !a.current) put("end", a.end)
                                if (a.current) put("current", true)
                            })
                        }
                        if (adArr.length() > 0) put("addresses", adArr)

                        val wArr = JSONArray()
                        for (w in c.work) {
                            if (w.organization.isNotBlank() || !w.title.isNullOrBlank()) {
                                wArr.put(JSONObject().apply {
                                    put("organization", w.organization)
                                    if (!w.title.isNullOrBlank()) put("title", w.title)
                                    if (!w.start.isNullOrBlank()) put("start", w.start)
                                    if (!w.end.isNullOrBlank() && !w.current) put("end", w.end)
                                    if (w.current) put("current", true)
                                    if (!w.note.isNullOrBlank()) put("note", w.note)
                                })
                            }
                        }
                        if (wArr.length() > 0) put("work", wArr)

                        val dArr = JSONArray()
                        for (d in c.dates) {
                            if (d.date.isNotBlank()) {
                                dArr.put(JSONObject().apply {
                                    put("kind", d.kind.name.lowercase())
                                    put("date", d.date)
                                    if (!d.label.isNullOrBlank()) put("label", d.label)
                                })
                            }
                        }
                        if (dArr.length() > 0) put("dates", dArr)

                        val sArr = JSONArray()
                        for (s in c.socials) {
                            if (s.handle.isNotBlank()) {
                                sArr.put(JSONObject().apply {
                                    put("platform", s.platform)
                                    put("handle", s.handle)
                                })
                            }
                        }
                        if (sArr.length() > 0) put("socials", sArr)
                    }
                    arr.put(jo)
                }
                val root = JSONObject().apply {
                    put("version", "1.0")
                    put("exportedAt", Instant.now().toString())
                    put("addressBooks", JSONArray().apply {
                        for (book in addressBooks) {
                            put(JSONObject().apply {
                                put("id", book.id)
                                put("name", book.name)
                            })
                        }
                    })
                    put("contacts", arr)
                }
                ExportResult(
                    filename = "sealbook-contacts-backup-$today.json",
                    mimeType = "application/json",
                    data = root.toString(2)
                )
            }
        }
    }
}
