package com.sealbook.app.data.importer

import com.sealbook.app.data.model.*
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

private class ImportLimitException(message: String) : IllegalArgumentException(message)

object ImportExportManager {
    const val MAX_IMPORT_BYTES = 5 * 1024 * 1024
    const val MAX_IMPORTED_CONTACTS = 1_000

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val s = optString(key)
        return s.ifBlank { null }
    }

    fun parseImportContent(
        filename: String,
        content: String,
        targetAddressBookId: String
    ): ImportResult {
        if (content.toByteArray(Charsets.UTF_8).size > MAX_IMPORT_BYTES) {
            throw IllegalArgumentException("Import files must be 5 MB or smaller.")
        }
        val trimmed = content.trim()
        val lowerName = filename.lowercase()

        // 1. JSON check
        if (lowerName.endsWith(".json") || trimmed.startsWith("[") || trimmed.startsWith("{")) {
            try {
                val drafts = mutableListOf<ContactDraft>()
                val jsonArray = if (trimmed.startsWith("[")) {
                    JSONArray(trimmed)
                } else {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("contacts") ?: JSONArray().apply { put(root) }
                }

                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                    if (name.isEmpty()) continue

                    val nickname = obj.optNullableString("nickname")
                    val pronouns = obj.optNullableString("pronouns")
                    val notes = obj.optNullableString("notes")
                    val avatar = obj.optNullableString("avatar")
                    val bookId = resolveAddressBookId(obj.optString("addressBookId", targetAddressBookId))

                    val emails = mutableListOf<ContactChannel>()
                    obj.optJSONArray("emails")?.let { ems ->
                        for (e in 0 until ems.length()) {
                            val eo = ems.optJSONObject(e) ?: continue
                            val v = eo.optString("value", "").trim()
                            if (v.isNotEmpty()) {
                                val kStr = eo.optString("kind", "HOME").uppercase()
                                val k = try { ChannelKind.valueOf(kStr) } catch (_: Exception) { ChannelKind.HOME }
                                emails.add(ContactChannel(kind = k, label = eo.optNullableString("label"), value = v))
                            }
                        }
                    }

                    val phones = mutableListOf<ContactChannel>()
                    obj.optJSONArray("phones")?.let { phs ->
                        for (p in 0 until phs.length()) {
                            val po = phs.optJSONObject(p) ?: continue
                            val v = po.optString("value", "").trim()
                            if (v.isNotEmpty()) {
                                val kStr = po.optString("kind", "MOBILE").uppercase()
                                val k = try { ChannelKind.valueOf(kStr) } catch (_: Exception) { ChannelKind.MOBILE }
                                phones.add(ContactChannel(kind = k, label = po.optNullableString("label"), value = v))
                            }
                        }
                    }

                    var address: ContactAddress? = null
                    obj.optJSONObject("address")?.let { ao ->
                        address = ContactAddress(
                            street1 = ao.optNullableString("street1"),
                            street2 = ao.optNullableString("street2"),
                            locality = ao.optNullableString("locality"),
                            region = ao.optNullableString("region"),
                            postcode = ao.optNullableString("postcode"),
                            country = ao.optNullableString("country"),
                        )
                    }

                    val workList = mutableListOf<ContactWork>()
                    obj.optJSONArray("work")?.let { wArr ->
                        for (w in 0 until wArr.length()) {
                            val wo = wArr.optJSONObject(w) ?: continue
                            val org = wo.optString("organization", "").trim()
                            val title = wo.optNullableString("title")
                            if (org.isNotEmpty() || title != null) {
                                workList.add(ContactWork(organization = org, title = title))
                            }
                        }
                    }

                    val dates = mutableListOf<ContactDate>()
                    obj.optJSONArray("dates")?.let { dArr ->
                        for (d in 0 until dArr.length()) {
                            val doObj = dArr.optJSONObject(d) ?: continue
                            val dVal = doObj.optString("date", "").trim()
                            if (dVal.isNotEmpty()) {
                                val kStr = doObj.optString("kind", "BIRTHDAY").uppercase()
                                val k = try { ContactDateKind.valueOf(kStr) } catch (_: Exception) { ContactDateKind.BIRTHDAY }
                                dates.add(ContactDate(kind = k, label = doObj.optNullableString("label"), date = dVal))
                            }
                        }
                    }

                    val socials = mutableListOf<ContactSocial>()
                    obj.optJSONArray("socials")?.let { sArr ->
                        for (s in 0 until sArr.length()) {
                            val so = sArr.optJSONObject(s) ?: continue
                            val handle = so.optString("handle", "").trim()
                            if (handle.isNotEmpty()) {
                                socials.add(ContactSocial(platform = so.optString("platform", "x"), handle = handle))
                            }
                        }
                    }

                    drafts.add(
                        ContactDraft(
                            name = name,
                            nickname = nickname,
                            pronouns = pronouns,
                            emails = if (emails.isNotEmpty()) emails else listOf(ContactChannel(kind = ChannelKind.HOME)),
                            phones = if (phones.isNotEmpty()) phones else listOf(ContactChannel(kind = ChannelKind.MOBILE)),
                            address = address,
                            work = workList,
                            dates = dates,
                            socials = socials,
                            notes = notes,
                            avatar = avatar,
                            addressBookId = bookId,
                        )
                    )
                }

                if (drafts.isNotEmpty()) {
                    if (drafts.size > MAX_IMPORTED_CONTACTS) {
                        throw ImportLimitException("Import contains too many contacts (maximum 1,000).")
                    }
                    return ImportResult("JSON", drafts)
                }
            } catch (e: ImportLimitException) {
                throw e
            } catch (_: Exception) {
                // Not valid JSON, continue to vCard or CSV
            }
        }

        // 2. vCard check
        if (lowerName.endsWith(".vcf") || trimmed.contains("BEGIN:VCARD", ignoreCase = true)) {
            val (contacts, skipped) = VCardEngine.importVCard(trimmed, targetAddressBookId)
            if (contacts.isNotEmpty()) {
                if (contacts.size > MAX_IMPORTED_CONTACTS) {
                    throw ImportLimitException("Import contains too many contacts (maximum 1,000).")
                }
                return ImportResult("vCard", contacts, skipped)
            }
        }

        // 3. Fallback CSV
        val (contacts, skipped) = CsvEngine.importCsvContacts(trimmed, targetAddressBookId)
        if (contacts.size > MAX_IMPORTED_CONTACTS) {
                    throw ImportLimitException("Import contains too many contacts (maximum 1,000).")
        }
        return ImportResult("CSV", contacts, skipped)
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

                        c.address?.let { a ->
                            put("address", JSONObject().apply {
                                if (!a.street1.isNullOrBlank()) put("street1", a.street1)
                                if (!a.street2.isNullOrBlank()) put("street2", a.street2)
                                if (!a.locality.isNullOrBlank()) put("locality", a.locality)
                                if (!a.region.isNullOrBlank()) put("region", a.region)
                                if (!a.postcode.isNullOrBlank()) put("postcode", a.postcode)
                                if (!a.country.isNullOrBlank()) put("country", a.country)
                            })
                        }

                        val wArr = JSONArray()
                        for (w in c.work) {
                            if (w.organization.isNotBlank() || !w.title.isNullOrBlank()) {
                                wArr.put(JSONObject().apply {
                                    put("organization", w.organization)
                                    if (!w.title.isNullOrBlank()) put("title", w.title)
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
