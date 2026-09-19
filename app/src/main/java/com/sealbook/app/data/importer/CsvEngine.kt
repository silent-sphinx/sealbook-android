package com.sealbook.app.data.importer

import com.sealbook.app.data.model.*
import java.util.UUID

object CsvEngine {

    fun parseCsvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        var currentCell = StringBuilder()
        var insideQuote = false
        var i = 0

        while (i < text.length) {
            val char = text[i]
            val nextChar = if (i + 1 < text.length) text[i + 1] else null

            if (insideQuote) {
                if (char == '"') {
                    if (nextChar == '"') {
                        currentCell.append('"')
                        i += 2
                        continue
                    } else {
                        insideQuote = false
                        i++
                        continue
                    }
                } else {
                    currentCell.append(char)
                    i++
                    continue
                }
            } else {
                if (char == '"') {
                    insideQuote = true
                    i++
                    continue
                } else if (char == ',') {
                    currentRow.add(currentCell.toString().trim())
                    currentCell = StringBuilder()
                    i++
                    continue
                } else if (char == '\r' || char == '\n') {
                    currentRow.add(currentCell.toString().trim())
                    currentCell = StringBuilder()
                    if (currentRow.any { it.isNotEmpty() }) {
                        rows.add(currentRow)
                    }
                    currentRow = mutableListOf()
                    if (char == '\r' && nextChar == '\n') {
                        i += 2
                    } else {
                        i++
                    }
                    continue
                } else {
                    currentCell.append(char)
                    i++
                    continue
                }
            }
        }

        if (currentCell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentCell.toString().trim())
            if (currentRow.any { it.isNotEmpty() }) {
                rows.add(currentRow)
            }
        }

        return rows
    }

    private fun escapeCsv(v: String?): String {
        if (v == null) return ""
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"${v.replace("\"", "\"\"")}\""
        }
        return v
    }

    fun parseCsvContacts(text: String, targetAddressBookId: String): List<ContactDraft> {
        val rows = parseCsvRows(text)
        if (rows.isEmpty()) return emptyList()

        val headerRow = rows[0]
        val headerMap = headerRow.mapIndexed { idx, h -> h.trim().lowercase() to idx }.toMap()

        fun getCol(row: List<String>, vararg names: String): String? {
            for (name in names) {
                val idx = headerMap[name.lowercase()] ?: continue
                val valStr = row.getOrNull(idx)?.trim()
                if (!valStr.isNullOrEmpty()) return valStr
            }
            return null
        }

        val contacts = mutableListOf<ContactDraft>()

        for (r in 1 until rows.size) {
            val row = rows[r]
            if (row.all { it.isBlank() }) continue

            val fullName = getCol(row, "name", "full name", "display name", "contact name")
            val firstName = getCol(row, "first name", "given name", "firstname")
            val lastName = getCol(row, "last name", "family name", "surname", "lastname")

            val resolvedName = fullName ?: listOfNotNull(firstName, lastName).joinToString(" ").ifBlank { null } ?: "Untitled"

            val nickname = getCol(row, "nickname", "nick name")
            val pronouns = getCol(row, "pronouns", "x-pronouns")

            val emails = mutableListOf<ContactChannel>()
            listOf(
                Pair(getCol(row, "email 1 (home)", "home email", "email 1", "email", "e-mail"), ChannelKind.HOME),
                Pair(getCol(row, "email 2 (work)", "work email", "email 2"), ChannelKind.WORK),
                Pair(getCol(row, "email 3", "other email"), ChannelKind.CUSTOM)
            ).forEach { (v, k) ->
                if (!v.isNullOrBlank()) emails.add(ContactChannel(kind = k, value = v))
            }

            val phones = mutableListOf<ContactChannel>()
            listOf(
                Pair(getCol(row, "phone 1 (mobile)", "mobile phone", "cell phone", "phone 1", "phone"), ChannelKind.MOBILE),
                Pair(getCol(row, "phone 2 (home)", "home phone", "phone 2"), ChannelKind.HOME),
                Pair(getCol(row, "phone 3 (work)", "work phone", "business phone", "phone 3"), ChannelKind.WORK)
            ).forEach { (v, k) ->
                if (!v.isNullOrBlank()) phones.add(ContactChannel(kind = k, value = v))
            }

            val org = getCol(row, "organization", "company", "company name")
            val title = getCol(row, "job title", "title", "role")
            val workList = if (!org.isNullOrBlank() || !title.isNullOrBlank()) {
                listOf(ContactWork(organization = org ?: "", title = title))
            } else emptyList()

            val street = getCol(row, "address street", "street", "address", "home street")
            val city = getCol(row, "address city", "city", "locality", "home city")
            val state = getCol(row, "address state", "state", "region", "home state")
            val zip = getCol(row, "address postcode", "postcode", "zip", "zip code", "home postal code")
            val country = getCol(row, "address country", "country", "home country")

            val addressObj = if (street != null || city != null || state != null || zip != null || country != null) {
                ContactAddress(
                    street1 = street,
                    locality = city,
                    region = state,
                    postcode = zip,
                    country = country
                )
            } else null

            val dates = mutableListOf<ContactDate>()
            getCol(row, "birthday", "birth date")?.let {
                dates.add(ContactDate(kind = ContactDateKind.BIRTHDAY, date = it))
            }
            getCol(row, "anniversary")?.let {
                dates.add(ContactDate(kind = ContactDateKind.ANNIVERSARY, date = it))
            }

            val socials = mutableListOf<ContactSocial>()
            getCol(row, "social x/twitter", "x", "twitter")?.let {
                socials.add(ContactSocial(platform = "x", handle = it))
            }
            getCol(row, "social github", "github")?.let {
                socials.add(ContactSocial(platform = "github", handle = it))
            }

            val notes = getCol(row, "notes", "note", "memo")

            contacts.add(
                ContactDraft(
                    name = resolvedName,
                    nickname = nickname,
                    pronouns = pronouns,
                    emails = if (emails.isNotEmpty()) emails else listOf(ContactChannel(kind = ChannelKind.HOME)),
                    phones = if (phones.isNotEmpty()) phones else listOf(ContactChannel(kind = ChannelKind.MOBILE)),
                    address = addressObj,
                    work = workList,
                    dates = dates,
                    socials = socials,
                    notes = notes,
                    addressBookId = resolveAddressBookId(targetAddressBookId)
                )
            )
        }

        return contacts
    }

    fun serializeCsvContacts(contacts: List<Contact>, addressBooks: List<AddressBook>): String {
        val bookMap = addressBooks.associate { it.id to it.name }

        val headers = listOf(
            "Name", "First Name", "Last Name", "Nickname", "Pronouns", "Address Book",
            "Email 1 (Home)", "Email 2 (Work)", "Phone 1 (Mobile)", "Phone 2 (Home)", "Phone 3 (Work)",
            "Organization", "Job Title", "Address Street", "Address City", "Address State",
            "Address Postcode", "Address Country", "Birthday", "Anniversary", "Social X/Twitter",
            "Social GitHub", "Notes"
        )

        val sb = StringBuilder()
        sb.append(headers.joinToString(",")).append("\r\n")

        for (c in contacts) {
            val parts = c.name.trim().split(Regex("\\s+"))
            val first = parts.firstOrNull() ?: ""
            val last = if (parts.size > 1) parts.subList(1, parts.size).joinToString(" ") else ""

            val eHome = c.emails.find { it.kind == ChannelKind.HOME }?.value ?: c.emails.getOrNull(0)?.value
            val eWork = c.emails.find { it.kind == ChannelKind.WORK }?.value ?: c.emails.getOrNull(1)?.value

            val pMob = c.phones.find { it.kind == ChannelKind.MOBILE }?.value ?: c.phones.getOrNull(0)?.value
            val pHome = c.phones.find { it.kind == ChannelKind.HOME }?.value ?: c.phones.getOrNull(1)?.value
            val pWork = c.phones.find { it.kind == ChannelKind.WORK }?.value ?: c.phones.getOrNull(2)?.value

            val bday = c.dates.find { it.kind == ContactDateKind.BIRTHDAY }?.date
            val anniv = c.dates.find { it.kind == ContactDateKind.ANNIVERSARY }?.date

            val xSoc = c.socials.find { it.platform.equals("x", ignoreCase = true) || it.platform.equals("twitter", ignoreCase = true) }?.handle
            val ghSoc = c.socials.find { it.platform.equals("github", ignoreCase = true) }?.handle

            val row = listOf(
                escapeCsv(c.name),
                escapeCsv(first),
                escapeCsv(last),
                escapeCsv(c.nickname),
                escapeCsv(c.pronouns),
                escapeCsv(bookMap[c.addressBookId] ?: DEFAULT_ADDRESS_BOOK_NAME),
                escapeCsv(eHome),
                escapeCsv(eWork),
                escapeCsv(pMob),
                escapeCsv(pHome),
                escapeCsv(pWork),
                escapeCsv(c.work.firstOrNull()?.organization),
                escapeCsv(c.work.firstOrNull()?.title),
                escapeCsv(listOfNotNull(c.address?.street1, c.address?.street2).joinToString(", ").ifBlank { null }),
                escapeCsv(c.address?.locality),
                escapeCsv(c.address?.region),
                escapeCsv(c.address?.postcode),
                escapeCsv(c.address?.country),
                escapeCsv(bday),
                escapeCsv(anniv),
                escapeCsv(xSoc),
                escapeCsv(ghSoc),
                escapeCsv(c.notes)
            )

            sb.append(row.joinToString(",")).append("\r\n")
        }

        return sb.toString()
    }
}
