package com.sealbook.app.data.importer

import com.sealbook.app.data.model.*
import org.json.JSONArray
import org.json.JSONObject

object CsvEngine {

    /**
     * Column set written on export, matching the web client exactly so a file
     * from either one restores in the other.
     *
     * The trailing `(JSON)` columns are what make the format lossless: the plain
     * columns hold one home email, one work email and so on, which is what other
     * address-book programs understand, while these carry the whole list. An
     * importer that knows about them loses nothing; one that does not still reads
     * the basics.
     */
    private val HEADERS = listOf(
        "Name",
        "Nickname",
        "Pronouns",
        "Avatar",
        "Email (Home)",
        "Email (Work)",
        "Phone (Mobile)",
        "Phone (Home)",
        "Phone (Work)",
        "Birthday",
        "Anniversary",
        "Socials",
        "Organization",
        "Job Title",
        "Street 1",
        "Street 2",
        "City",
        "Region",
        "Postal Code",
        "Country",
        "Notes",
        "Address Book",
        "Address Book ID",
        "Emails (JSON)",
        "Phones (JSON)",
        "Dates (JSON)",
        "Socials (JSON)",
        "Work (JSON)",
        "Address (JSON)",
        "Created At",
        "Updated At",
    )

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

    /**
     * Quotes a cell, and defuses a value a spreadsheet would treat as a formula.
     *
     * A cell opening with `=`, `+`, `-` or `@` is executed by Excel and Sheets,
     * so exported contact data could run as a formula in whoever opens it. The
     * leading apostrophe is the standard way to mark it as text; `unguard` on the
     * way back in removes it.
     */
    private fun escapeCsv(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val guarded = if (value.first() in "=+-@") "'$value" else value
        return if (guarded.contains(",") || guarded.contains("\"") ||
            guarded.contains("\n") || guarded.contains("\r")
        ) {
            "\"${guarded.replace("\"", "\"\"")}\""
        } else {
            guarded
        }
    }

    /** Undoes `escapeCsv`'s formula guard, leaving any other apostrophe alone. */
    private fun unguard(value: String): String =
        if (value.length >= 2 && value[0] == '\'' && value[1] in "=+-@") value.substring(1) else value

    private fun normalizeHeader(header: String): String =
        header.lowercase().replace(Regex("[\\s_-]+"), "")

    private fun channelsToJson(channels: List<ContactChannel>): String {
        val array = JSONArray()
        for (channel in channels) {
            array.put(JSONObject().apply {
                put("id", channel.id)
                // Lowercase, to match the web client's model.
                put("kind", channel.kind.name.lowercase())
                put("value", channel.value)
                if (!channel.label.isNullOrBlank()) put("label", channel.label)
            })
        }
        return array.toString()
    }

    private fun jsonToChannels(raw: String, fallback: List<ContactChannel>): List<ContactChannel> {
        return runCatching {
            val array = JSONArray(raw)
            val out = mutableListOf<ContactChannel>()
            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index) ?: continue
                val value = entry.optString("value", "").trim()
                if (value.isEmpty()) continue
                val kind = runCatching {
                    ChannelKind.valueOf(entry.optString("kind", "home").uppercase())
                }.getOrDefault(ChannelKind.HOME)
                val label = entry.optString("label", "").trim().ifEmpty { null }
                out.add(ContactChannel(kind = kind, label = label, value = value))
            }
            out.ifEmpty { fallback }
        }.getOrDefault(fallback)
    }

    private fun datesToJson(dates: List<ContactDate>): String {
        val array = JSONArray()
        for (date in dates) {
            array.put(JSONObject().apply {
                put("id", date.id)
                put("kind", date.kind.name.lowercase())
                put("date", date.date)
                if (!date.label.isNullOrBlank()) put("label", date.label)
            })
        }
        return array.toString()
    }

    private fun jsonToDates(raw: String, fallback: List<ContactDate>): List<ContactDate> {
        return runCatching {
            val array = JSONArray(raw)
            val out = mutableListOf<ContactDate>()
            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index) ?: continue
                val value = entry.optString("date", "").trim()
                if (value.isEmpty()) continue
                val kind = when (entry.optString("kind", "birthday").lowercase()) {
                    "birthday", "birth" -> ContactDateKind.BIRTHDAY
                    "anniversary", "wedding" -> ContactDateKind.ANNIVERSARY
                    else -> ContactDateKind.CUSTOM
                }
                out.add(
                    ContactDate(
                        kind = kind,
                        label = entry.optString("label", "").trim().ifEmpty { null },
                        date = value,
                    )
                )
            }
            out.ifEmpty { fallback }
        }.getOrDefault(fallback)
    }

    private fun socialsToJson(socials: List<ContactSocial>): String {
        val array = JSONArray()
        for (social in socials) {
            array.put(JSONObject().apply {
                put("id", social.id)
                put("platform", social.platform)
                put("handle", social.handle)
            })
        }
        return array.toString()
    }

    private fun jsonToSocials(raw: String, fallback: List<ContactSocial>): List<ContactSocial> {
        return runCatching {
            val array = JSONArray(raw)
            val out = mutableListOf<ContactSocial>()
            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index) ?: continue
                val handle = entry.optString("handle", "").trim()
                if (handle.isEmpty()) continue
                out.add(
                    ContactSocial(
                        platform = entry.optString("platform", "custom").trim().ifEmpty { "custom" },
                        handle = handle,
                    )
                )
            }
            out.ifEmpty { fallback }
        }.getOrDefault(fallback)
    }

    private fun workToJson(work: List<ContactWork>): String {
        val array = JSONArray()
        for (row in work) {
            array.put(JSONObject().apply {
                put("id", row.id)
                put("organization", row.organization)
                if (!row.title.isNullOrBlank()) put("title", row.title)
            })
        }
        return array.toString()
    }

    private fun jsonToWork(raw: String, fallback: List<ContactWork>): List<ContactWork> {
        return runCatching {
            val array = JSONArray(raw)
            val out = mutableListOf<ContactWork>()
            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index) ?: continue
                val organization = entry.optString("organization", "").trim()
                val title = entry.optString("title", "").trim().ifEmpty { null }
                if (organization.isEmpty() && title == null) continue
                out.add(ContactWork(organization = organization, title = title))
            }
            out.ifEmpty { fallback }
        }.getOrDefault(fallback)
    }

    private fun addressToJson(address: ContactAddress?): String {
        if (address == null) return "null"
        return JSONObject().apply {
            address.street1?.let { put("street1", it) }
            address.street2?.let { put("street2", it) }
            address.locality?.let { put("locality", it) }
            address.region?.let { put("region", it) }
            address.postcode?.let { put("postcode", it) }
            address.country?.let { put("country", it) }
        }.toString()
    }

    private fun jsonToAddress(raw: String, fallback: ContactAddress?): ContactAddress? {
        if (raw == "null") return null
        return runCatching {
            val entry = JSONObject(raw)
            fun field(name: String): String? = entry.optString(name, "").trim().ifEmpty { null }
            val parsed = ContactAddress(
                street1 = field("street1"),
                street2 = field("street2"),
                locality = field("locality"),
                region = field("region"),
                postcode = field("postcode"),
                country = field("country"),
            )
            val empty = listOf(
                parsed.street1, parsed.street2, parsed.locality,
                parsed.region, parsed.postcode, parsed.country,
            ).all { it == null }
            if (empty) fallback else parsed
        }.getOrDefault(fallback)
    }

    fun parseCsvContacts(text: String, targetAddressBookId: String): List<ContactDraft> {
        val rows = parseCsvRows(text)
        if (rows.size < 2) return emptyList()

        val headers = rows[0].map { normalizeHeader(it) }
        val contacts = mutableListOf<ContactDraft>()

        for (r in 1 until rows.size) {
            val row = rows[r]
            if (row.all { it.isBlank() }) continue

            // Exact header match first, then a contained match, which is what lets
            // exports from other address books ("E-mail 1 - Value") come in too.
            fun get(vararg patterns: String): String? {
                for (pattern in patterns) {
                    val clean = normalizeHeader(pattern)
                    val index = headers.indexOfFirst { it == clean }
                        .takeIf { it >= 0 }
                        ?: headers.indexOfFirst { it.contains(clean) }
                    if (index >= 0) {
                        val value = row.getOrNull(index)?.trim()
                        if (!value.isNullOrEmpty()) return unguard(value)
                    }
                }
                return null
            }

            val fullName = get("name", "full name", "display name", "contact name")
            val firstName = get("first name", "given name")
            val lastName = get("last name", "family name", "surname")
            val nickname = get("nickname", "nick name")
            val pronouns = get("pronouns", "pronoun", "x-pronouns")

            val emails = mutableListOf<ContactChannel>()
            listOf(
                get("email (home)", "email 1 (home)", "home email", "email 1", "email", "e-mail") to ChannelKind.HOME,
                get("email (work)", "email 2 (work)", "work email", "email 2", "business email") to ChannelKind.WORK,
                get("email 3", "other email") to ChannelKind.CUSTOM,
            ).forEach { (value, kind) ->
                if (!value.isNullOrBlank() && emails.none { it.value.equals(value, ignoreCase = true) }) {
                    emails.add(ContactChannel(kind = kind, value = value))
                }
            }

            val phones = mutableListOf<ContactChannel>()
            listOf(
                get("phone (mobile)", "phone 1 (mobile)", "mobile phone", "cell phone", "phone 1", "mobile", "phone") to ChannelKind.MOBILE,
                get("phone (home)", "phone 2 (home)", "home phone", "phone 2") to ChannelKind.HOME,
                get("phone (work)", "phone 3 (work)", "work phone", "business phone", "phone 3") to ChannelKind.WORK,
            ).forEach { (value, kind) ->
                if (!value.isNullOrBlank() && phones.none { it.value == value }) {
                    phones.add(ContactChannel(kind = kind, value = value))
                }
            }

            val org = get("organization", "company", "company name")
            val title = get("job title", "title", "role", "position")
            val work = if (!org.isNullOrBlank() || !title.isNullOrBlank()) {
                listOf(ContactWork(organization = org ?: "", title = title))
            } else emptyList()

            val street1 = get("street 1", "address street", "street", "address", "home street")
            val street2 = get("street 2", "address line 2", "apartment", "suite")
            val city = get("city", "address city", "locality", "home city")
            val region = get("region", "address state", "state", "province", "home state")
            val postcode = get("postal code", "address postcode", "postcode", "zip", "zip code")
            val country = get("country", "address country", "home country")

            val address = if (listOf(street1, street2, city, region, postcode, country).any { it != null }) {
                ContactAddress(
                    street1 = street1,
                    street2 = street2,
                    locality = city,
                    region = region,
                    postcode = postcode,
                    country = country,
                )
            } else null

            val dates = mutableListOf<ContactDate>()
            get("birthday", "birth date", "date of birth", "bday")?.let {
                dates.add(ContactDate(kind = ContactDateKind.BIRTHDAY, date = it))
            }
            get("anniversary", "wedding")?.let {
                dates.add(ContactDate(kind = ContactDateKind.ANNIVERSARY, date = it))
            }

            val socials = mutableListOf<ContactSocial>()
            for (platform in listOf("github", "twitter", "linkedin", "instagram", "bluesky", "discord", "telegram", "mastodon")) {
                get("social $platform", platform)?.let {
                    socials.add(ContactSocial(platform = platform.replaceFirstChar { c -> c.uppercase() }, handle = it))
                }
            }
            get("social x/twitter", "x")?.let { handle ->
                if (socials.none { it.handle == handle }) {
                    socials.add(ContactSocial(platform = "Twitter / X", handle = handle))
                }
            }
            // The combined column the web client writes: "Platform:handle; …".
            get("socials", "social", "social media")?.let { combined ->
                for (piece in combined.split(';', ',')) {
                    val trimmed = piece.trim()
                    if (trimmed.isEmpty()) continue
                    val colon = trimmed.indexOf(':')
                    val social = if (colon > 0) {
                        ContactSocial(
                            platform = trimmed.substring(0, colon).trim(),
                            handle = trimmed.substring(colon + 1).trim(),
                        )
                    } else {
                        ContactSocial(platform = "Social", handle = trimmed)
                    }
                    if (social.handle.isNotEmpty() && socials.none { it.handle == social.handle }) {
                        socials.add(social)
                    }
                }
            }

            val notes = get("notes", "note", "memo", "comments", "description")
            val avatar = get("avatar", "photo")

            var name = fullName
                ?: listOfNotNull(firstName, lastName).joinToString(" ").ifBlank { null }
            if (name == null) name = emails.firstOrNull()?.value?.substringBefore("@")
            if (name == null) name = phones.firstOrNull()?.value
            if (name == null) continue

            // The JSON columns, when present, carry the complete lists rather than
            // the one-per-kind summary above.
            val fullEmails = get("emails (json)")?.let { jsonToChannels(it, emails) } ?: emails
            val fullPhones = get("phones (json)")?.let { jsonToChannels(it, phones) } ?: phones
            val fullDates = get("dates (json)")?.let { jsonToDates(it, dates) } ?: dates
            val fullSocials = get("socials (json)")?.let { jsonToSocials(it, socials) } ?: socials
            val fullWork = get("work (json)")?.let { jsonToWork(it, work) } ?: work
            val fullAddress = get("address (json)")?.let { jsonToAddress(it, address) } ?: address

            contacts.add(
                ContactDraft(
                    name = name,
                    nickname = nickname,
                    pronouns = pronouns,
                    emails = fullEmails.ifEmpty { listOf(ContactChannel(kind = ChannelKind.HOME)) },
                    phones = fullPhones.ifEmpty { listOf(ContactChannel(kind = ChannelKind.MOBILE)) },
                    address = fullAddress,
                    work = fullWork,
                    dates = fullDates,
                    socials = fullSocials,
                    notes = notes,
                    avatar = avatar,
                    addressBookId = resolveAddressBookId(get("address book id") ?: targetAddressBookId),
                    createdAt = get("created at"),
                    updatedAt = get("updated at"),
                )
            )
        }

        return contacts
    }

    fun serializeCsvContacts(contacts: List<Contact>, addressBooks: List<AddressBook>): String {
        val bookMap = addressBooks.associate { it.id to it.name }

        val sb = StringBuilder()
        sb.append(HEADERS.joinToString(",")).append("\r\n")

        for (c in contacts) {
            val row = listOf(
                escapeCsv(c.name),
                escapeCsv(c.nickname),
                escapeCsv(c.pronouns),
                escapeCsv(c.avatar),
                escapeCsv(c.emails.find { it.kind == ChannelKind.HOME }?.value),
                escapeCsv(c.emails.find { it.kind == ChannelKind.WORK }?.value),
                escapeCsv(c.phones.find { it.kind == ChannelKind.MOBILE }?.value),
                escapeCsv(c.phones.find { it.kind == ChannelKind.HOME }?.value),
                escapeCsv(c.phones.find { it.kind == ChannelKind.WORK }?.value),
                escapeCsv(c.dates.find { it.kind == ContactDateKind.BIRTHDAY }?.date),
                escapeCsv(c.dates.find { it.kind == ContactDateKind.ANNIVERSARY }?.date),
                escapeCsv(c.socials.joinToString("; ") { "${it.platform}:${it.handle}" }.ifBlank { null }),
                escapeCsv(c.work.firstOrNull()?.organization),
                escapeCsv(c.work.firstOrNull()?.title),
                escapeCsv(c.address?.street1),
                escapeCsv(c.address?.street2),
                escapeCsv(c.address?.locality),
                escapeCsv(c.address?.region),
                escapeCsv(c.address?.postcode),
                escapeCsv(c.address?.country),
                escapeCsv(c.notes),
                escapeCsv(bookMap[c.addressBookId] ?: DEFAULT_ADDRESS_BOOK_NAME),
                escapeCsv(c.addressBookId),
                escapeCsv(channelsToJson(c.emails)),
                escapeCsv(channelsToJson(c.phones)),
                escapeCsv(datesToJson(c.dates)),
                escapeCsv(socialsToJson(c.socials)),
                escapeCsv(workToJson(c.work)),
                escapeCsv(addressToJson(c.address)),
                escapeCsv(c.createdAt),
                escapeCsv(c.updatedAt),
            )

            sb.append(row.joinToString(",")).append("\r\n")
        }

        return sb.toString()
    }
}
