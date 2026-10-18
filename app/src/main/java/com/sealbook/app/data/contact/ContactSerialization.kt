package com.sealbook.app.data.contact

import com.sealbook.app.data.model.*
import com.sealbook.app.data.payload.PAYLOAD_SCHEMA_VERSION
import com.sealbook.app.data.payload.mergePayload
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

object ContactSerialization {

    /**
     * Every key this build writes for a card, including the ones it only writes
     * when the field is non-empty. See [mergePayload].
     */
    private val CARD_KEYS = listOf(
        "@type",
        "version",
        "name",
        ADDRESS_BOOK_ID_PROP,
        CONTACT_ARCHIVED_PROP,
        "nickNames",
        "emails",
        "phones",
        "addresses",
        "organizations",
        "titles",
        "speakToAs",
        "anniversaries",
        "onlineServices",
        "notes",
        CONTACT_PROFILE_PROP,
        CONTACT_ATTACHMENTS_PROP,
        "media",
        "created",
        "updated",
    )

    private const val CONTACT_ATTACHMENTS_PROP = "sealbook:attachments"

    private val ADDRESS_BOOK_KEYS = listOf("@type", "version", "name")

    /**
     * Longest the free-text notes field may be. Mirrors the web client's
     * MAX_CONTACT_NOTES_CHARS. Not a storage limit: a card is nowhere near the
     * 8 MB object ceiling. It keeps the card inside a padding bucket, whose
     * padded_size is stored and served in the clear and doubles each step, so a
     * card that can grow without bound turns every revision into a size delta
     * the server can read. 8 KiB of notes on a full card still lands in the
     * 16 KiB bucket.
     */
    const val MAX_CONTACT_NOTES_CHARS = 8192

    fun serializeCard(draft: ContactDraft): String {
        val root = JSONObject()
        root.put("@type", "Card")
        root.put("version", PAYLOAD_SCHEMA_VERSION)
        root.put("name", JSONObject().apply { put("full", draft.name.trim()) })
        root.put(ADDRESS_BOOK_ID_PROP, resolveAddressBookId(draft.addressBookId))
        if (draft.archived) {
            root.put(CONTACT_ARCHIVED_PROP, true)
        }

        val nickname = draft.nickname?.trim()
        if (!nickname.isNullOrEmpty()) {
            root.put("nickNames", JSONObject().apply {
                put("n1", JSONObject().apply { put("name", nickname) })
            })
        }

        val pronouns = draft.pronouns?.trim()
        if (!pronouns.isNullOrEmpty()) {
            root.put("speakToAs", JSONObject().apply {
                put("pronouns", pronouns)
            })
        }

        val filledEmails = draft.emails.filter { it.value.isNotBlank() }
        if (filledEmails.isNotEmpty()) {
            val emailsObj = JSONObject()
            filledEmails.forEachIndexed { index, ch ->
                val entry = JSONObject().apply {
                    put("address", ch.value.trim())
                    when (ch.kind) {
                        ChannelKind.WORK -> put("contexts", JSONObject().apply { put("work", true) })
                        ChannelKind.HOME -> put("contexts", JSONObject().apply { put("private", true) })
                        ChannelKind.MOBILE -> put("label", "Mobile")
                        ChannelKind.CUSTOM -> if (!ch.label.isNullOrBlank()) put("label", ch.label.trim())
                    }
                }
                emailsObj.put("e${index + 1}", entry)
            }
            root.put("emails", emailsObj)
        }

        val filledPhones = draft.phones.filter { it.value.isNotBlank() }
        if (filledPhones.isNotEmpty()) {
            val phonesObj = JSONObject()
            filledPhones.forEachIndexed { index, ch ->
                val entry = JSONObject().apply {
                    put("number", ch.value.trim())
                    when (ch.kind) {
                        ChannelKind.WORK -> put("contexts", JSONObject().apply { put("work", true) })
                        ChannelKind.HOME -> put("contexts", JSONObject().apply { put("private", true) })
                        ChannelKind.MOBILE -> put("features", JSONObject().apply { put("mobile", true) })
                        ChannelKind.CUSTOM -> if (!ch.label.isNullOrBlank()) put("label", ch.label.trim())
                    }
                }
                phonesObj.put("p${index + 1}", entry)
            }
            root.put("phones", phonesObj)
        }

        val addr = draft.address
        if (addr != null) {
            val streets = listOfNotNull(addr.street1?.trim(), addr.street2?.trim()).filter { it.isNotEmpty() }
            val hasContent = streets.isNotEmpty() ||
                !addr.locality.isNullOrBlank() ||
                !addr.region.isNullOrBlank() ||
                !addr.postcode.isNullOrBlank() ||
                !addr.country.isNullOrBlank()

            if (hasContent) {
                val addrEntry = JSONObject().apply {
                    if (streets.isNotEmpty()) {
                        put("street", JSONArray(streets))
                    }
                    if (!addr.locality.isNullOrBlank()) put("locality", addr.locality.trim())
                    if (!addr.region.isNullOrBlank()) put("region", addr.region.trim())
                    if (!addr.postcode.isNullOrBlank()) put("postCode", addr.postcode.trim())
                    if (!addr.country.isNullOrBlank()) put("country", addr.country.trim())
                }
                root.put("addresses", JSONObject().apply { put("a1", addrEntry) })
            }
        }

        val filledWork = draft.work.filter { it.organization.isNotBlank() }
        if (filledWork.isNotEmpty()) {
            val orgsObj = JSONObject()
            val titlesObj = JSONObject()
            // Two rows naming the same organization share one entry in
            // `organizations`, each contributing its own title, which is how the
            // round trip through `parseCard` stays stable.
            val orgKeys = linkedMapOf<String, String>()
            filledWork.forEach { w ->
                val name = w.organization.trim()
                val key = orgKeys.getOrPut(name) { "o${orgKeys.size + 1}" }
                orgsObj.put(key, JSONObject().apply { put("name", name) })
                if (!w.title.isNullOrBlank()) {
                    titlesObj.put("t${titlesObj.length() + 1}", JSONObject().apply {
                        put("name", w.title.trim())
                        put("kind", "title")
                        put("organization", key)
                    })
                }
            }
            root.put("organizations", orgsObj)
            if (titlesObj.length() > 0) {
                root.put("titles", titlesObj)
            }
        }

        val filledDates = draft.dates.filter { it.date.isNotBlank() }
        if (filledDates.isNotEmpty()) {
            val datesObj = JSONObject()
            filledDates.forEachIndexed { index, d ->
                val entry = JSONObject().apply {
                    put("date", d.date.trim())
                    val k = when (d.kind) {
                        ContactDateKind.BIRTHDAY -> "birth"
                        ContactDateKind.ANNIVERSARY -> "wedding"
                        ContactDateKind.CUSTOM -> "other"
                    }
                    put("kind", k)
                    if (d.kind == ContactDateKind.CUSTOM && !d.label.isNullOrBlank()) {
                        put("label", d.label.trim())
                    }
                }
                datesObj.put("a${index + 1}", entry)
            }
            root.put("anniversaries", datesObj)
        }

        val filledSocials = draft.socials.filter { it.handle.isNotBlank() }
        if (filledSocials.isNotEmpty()) {
            val socialsObj = JSONObject()
            filledSocials.forEachIndexed { index, s ->
                val entry = JSONObject().apply {
                    put("service", s.platform.trim().ifEmpty { "custom" })
                    put("user", s.handle.trim())
                }
                socialsObj.put("os${index + 1}", entry)
            }
            root.put("onlineServices", socialsObj)
        }

        val notes = draft.notes?.trim()
        if (!notes.isNullOrEmpty()) {
            root.put("notes", JSONObject().apply {
                put("n1", JSONObject().apply { put("note", notes) })
            })
        }

        val avatar = draft.avatar?.trim()
        if (!avatar.isNullOrEmpty()) {
            root.put("media", JSONObject().apply {
                put("avatar", JSONObject().apply {
                    put("kind", "photo")
                    put("uri", avatar)
                })
            })
        }

        ContactProfileSerialization.serialize(draft.profile)?.let {
            root.put(CONTACT_PROFILE_PROP, it)
        }

        if (draft.attachments.isNotEmpty()) {
            val arr = JSONArray()
            draft.attachments.forEach { a ->
                arr.put(JSONObject().apply {
                    put("id", a.id)
                    put("filename", a.filename)
                    put("mimeType", a.mimeType)
                    put("byteSize", a.byteSize)
                    a.width?.let { put("width", it) }
                    a.height?.let { put("height", it) }
                    put("adk", a.adk)
                    put("contentHash", a.contentHash)
                    put("chunkSize", a.chunkSize)
                    put("chunkCount", a.chunkCount)
                    a.displayWidth?.let { put("displayWidth", it) }
                    a.thumbnail?.let { put("thumbnail", it) }
                })
            }
            root.put(CONTACT_ATTACHMENTS_PROP, arr)
        }

        val nowIso = Instant.now().toString()
        root.put("created", draft.createdAt ?: nowIso)
        root.put("updated", nowIso)

        // Merged onto the stored payload, so a property this build does not own
        // survives an edit here instead of being dropped.
        return mergePayload(draft.raw, root, CARD_KEYS)
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val s = optString(key)
        return s.ifBlank { null }
    }

    fun parseCard(id: String, raw: String, ciphertext: String = "", paddedSize: Long = 0L): Contact {
        val root = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }

        val nameObj = root.optJSONObject("name")
        val structuredName = listOfNotNull(
            nameObj?.optString("given", "")?.trim()?.ifEmpty { null },
            nameObj?.optString("family", "")?.trim()?.ifEmpty { null },
                nameObj?.optString("givenName", "")?.trim()?.ifEmpty { null },
                nameObj?.optString("familyName", "")?.trim()?.ifEmpty { null },
        ).joinToString(" ")
        val componentName = nameObj?.optJSONArray("components")?.let { components ->
            (0 until components.length()).mapNotNull { index ->
                components.optJSONObject(index)?.optString("value", "")?.trim()?.ifEmpty { null }
            }.joinToString(" ").ifEmpty { null }
        }
        val fullName = listOfNotNull(
            nameObj?.optString("full", "")?.trim()?.ifEmpty { null },
            nameObj?.optString("formatted", "")?.trim()?.ifEmpty { null },
            nameObj?.optString("value", "")?.trim()?.ifEmpty { null },
            structuredName.ifEmpty { null },
            componentName,
            root.optString("fullName", "").trim().ifEmpty { null },
            root.optString("displayName", "").trim().ifEmpty { null },
            root.optString("name", "").trim().ifEmpty { null },
        ).firstOrNull() ?: "Untitled"

        val nickName = root.optJSONObject("nickNames")?.optJSONObject("n1")?.optNullableString("name")
            ?: root.optJSONObject("nicknames")?.optJSONObject("n1")?.optNullableString("name")

        val pronouns = root.optJSONObject("speakToAs")?.optNullableString("pronouns")
            ?: root.optNullableString("pronouns")

        val addressBookId = resolveAddressBookId(root.optString(ADDRESS_BOOK_ID_PROP, DEFAULT_ADDRESS_BOOK_ID))
        val archived = root.opt(CONTACT_ARCHIVED_PROP) == true

        val emails = mutableListOf<ContactChannel>()
        root.optJSONObject("emails")?.let { ems ->
            val keys = ems.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val entry = ems.getJSONObject(k)
                val addr = entry.optString("address", "").trim()
                if (addr.isNotEmpty()) {
                    val contexts = entry.optJSONObject("contexts")
                    val label = entry.optString("label", "").trim()
                    val kind = when {
                        label.equals("mobile", ignoreCase = true) -> ChannelKind.MOBILE
                        contexts?.optBoolean("work") == true -> ChannelKind.WORK
                        contexts?.optBoolean("private") == true -> ChannelKind.HOME
                        label.isNotEmpty() -> ChannelKind.CUSTOM
                        else -> ChannelKind.HOME
                    }
                    emails.add(ContactChannel(
                        id = k,
                        kind = kind,
                        label = if (kind == ChannelKind.CUSTOM) label else null,
                        value = addr
                    ))
                }
            }
        }

        val phones = mutableListOf<ContactChannel>()
        root.optJSONObject("phones")?.let { phs ->
            val keys = phs.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val entry = phs.getJSONObject(k)
                val num = entry.optString("number", "").ifEmpty {
                    entry.optString("phoneNumber", "")
                }.trim()
                if (num.isNotEmpty()) {
                    val features = entry.optJSONObject("features")
                    val contexts = entry.optJSONObject("contexts")
                    val label = entry.optString("label", "").trim()
                    val kind = when {
                        features?.optBoolean("mobile") == true -> ChannelKind.MOBILE
                        label.equals("mobile", ignoreCase = true) -> ChannelKind.MOBILE
                        contexts?.optBoolean("work") == true -> ChannelKind.WORK
                        contexts?.optBoolean("private") == true -> ChannelKind.HOME
                        label.isNotEmpty() -> ChannelKind.CUSTOM
                        else -> ChannelKind.MOBILE
                    }
                    phones.add(ContactChannel(
                        id = k,
                        kind = kind,
                        label = if (kind == ChannelKind.CUSTOM) label else null,
                        value = num
                    ))
                }
            }
        }

        var address: ContactAddress? = null
        root.optJSONObject("addresses")?.let { addrs ->
            val keys = addrs.keys()
            if (keys.hasNext()) {
                val k = keys.next()
                val a = addrs.getJSONObject(k)
                var s1: String? = null
                var s2: String? = null
                val streetArr = a.optJSONArray("street")
                if (streetArr != null) {
                    s1 = streetArr.optString(0, null)
                    s2 = streetArr.optString(1, null)
                } else {
                    val sStr = a.optString("street", "")
                    if (sStr.isNotEmpty()) s1 = sStr
                }
                address = ContactAddress(
                    street1 = s1?.ifBlank { null },
                    street2 = s2?.ifBlank { null },
                    locality = a.optString("locality", "").ifBlank { null },
                    region = a.optString("region", "").ifBlank { null },
                    postcode = a.optString("postCode", "").ifBlank { a.optString("postcode", "").ifBlank { null } },
                    country = a.optString("country", "").ifBlank { null }
                )
            }
        }

        val work = mutableListOf<ContactWork>()
        val orgs = root.optJSONObject("organizations")
        val titles = root.optJSONObject("titles")
        if (orgs != null) {
            val oKeys = orgs.keys()
            while (oKeys.hasNext()) {
                val ok = oKeys.next()
                val orgName = orgs.getJSONObject(ok).optString("name", "").trim()
                // One row per title held at this organization. Taking only the
                // first match dropped the rest, and editing the contact then saved
                // the reduced list back over the real one.
                val linkedTitles = mutableListOf<Pair<String, String>>()
                if (titles != null) {
                    val tKeys = titles.keys()
                    while (tKeys.hasNext()) {
                        val tk = tKeys.next()
                        val tObj = titles.getJSONObject(tk)
                        val titleName = tObj.optString("name", "").trim()
                        if (tObj.optString("organization") == ok && titleName.isNotEmpty()) {
                            linkedTitles.add(tk to titleName)
                        }
                    }
                }
                if (linkedTitles.isEmpty()) {
                    if (orgName.isNotEmpty()) {
                        work.add(ContactWork(id = ok, organization = orgName, title = null))
                    }
                } else {
                    for ((titleId, titleName) in linkedTitles) {
                        work.add(ContactWork(id = "$ok:$titleId", organization = orgName, title = titleName))
                    }
                }
            }
        }

        val dates = mutableListOf<ContactDate>()
        root.optJSONObject("anniversaries")?.let { anns ->
            val aKeys = anns.keys()
            while (aKeys.hasNext()) {
                val ak = aKeys.next()
                val entry = anns.getJSONObject(ak)
                val dateStr = entry.optString("date", "").trim()
                if (dateStr.isNotEmpty()) {
                    val rawKind = entry.optString("kind", "birth").lowercase()
                    val kind = when (rawKind) {
                        "birth", "birthday" -> ContactDateKind.BIRTHDAY
                        "wedding", "anniversary" -> ContactDateKind.ANNIVERSARY
                        else -> ContactDateKind.CUSTOM
                    }
                    dates.add(ContactDate(
                        id = ak,
                        kind = kind,
                        label = entry.optNullableString("label"),
                        date = dateStr
                    ))
                }
            }
        }

        val socials = mutableListOf<ContactSocial>()
        root.optJSONObject("onlineServices")?.let { svcs ->
            val sKeys = svcs.keys()
            while (sKeys.hasNext()) {
                val sk = sKeys.next()
                val entry = svcs.getJSONObject(sk)
                val handle = entry.optString("user", "").ifEmpty {
                    entry.optString("uri", "")
                }.trim()
                if (handle.isNotEmpty()) {
                    val svc = entry.optString("service", "custom").trim()
                    socials.add(ContactSocial(id = sk, platform = svc, handle = handle))
                }
            }
        }

        var notes: String? = null
        val notesObj = root.optJSONObject("notes")
        if (notesObj != null) {
            val firstKey = notesObj.keys().asSequence().firstOrNull()
            if (firstKey != null) {
                notes = notesObj.getJSONObject(firstKey).optNullableString("note")
            }
        } else {
            notes = root.optNullableString("notes")
        }

        var avatar: String? = null
        val mediaObj = root.optJSONObject("media")
        if (mediaObj != null) {
            avatar = mediaObj.optJSONObject("avatar")?.optNullableString("uri")
                ?: mediaObj.optJSONObject("avatar")?.optNullableString("href")
        }
        if (avatar.isNullOrBlank()) {
            val photosObj = root.optJSONObject("photos")
            if (photosObj != null) {
                val pk = photosObj.keys().asSequence().firstOrNull()
                if (pk != null) {
                    avatar = photosObj.getJSONObject(pk).optNullableString("uri")
                        ?: photosObj.getJSONObject(pk).optNullableString("href")
                }
            }
        }
        if (avatar.isNullOrBlank()) {
            val pObj = root.optJSONObject("photo")
            avatar = pObj?.optNullableString("uri") ?: pObj?.optNullableString("href")
        }
        if (avatar.isNullOrBlank()) {
            avatar = root.optNullableString("avatar")
        }

        val storedName = fullName.takeUnless {
            it.equals("Untitled", ignoreCase = true) ||
                (it.equals("Work", ignoreCase = true) && work.any {
                    it.organization.equals("Work", ignoreCase = true)
                })
        }
        val displayName = storedName
            ?: nickName
            ?: emails.firstOrNull()?.value?.substringBefore("@")?.replace('.', ' ')?.replace('_', ' ')
            ?: phones.firstOrNull()?.value
            ?: UNNAMED_CONTACT_NAME

        val created = root.optNullableString("created") ?: root.optNullableString("createdAt")
        val updated = root.optNullableString("updated") ?: root.optNullableString("updatedAt")

        val attachments = mutableListOf<ContactAttachment>()
        root.optJSONArray(CONTACT_ATTACHMENTS_PROP)?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val attId = item.optString("id", "").ifEmpty { continue }
                val adk = item.optString("adk", "").ifEmpty { continue }
                attachments.add(ContactAttachment(
                    id = attId,
                    filename = item.optString("filename", ""),
                    mimeType = item.optString("mimeType", "application/octet-stream"),
                    byteSize = item.optLong("byteSize", 0L),
                    width = item.opt("width")?.toString()?.toIntOrNull(),
                    height = item.opt("height")?.toString()?.toIntOrNull(),
                    adk = adk,
                    contentHash = item.optString("contentHash", ""),
                    chunkSize = item.optInt("chunkSize", 0),
                    chunkCount = item.optInt("chunkCount", 0),
                    displayWidth = item.opt("displayWidth")?.toString()?.toIntOrNull(),
                    thumbnail = item.optNullableString("thumbnail"),
                ))
            }
        }

        return Contact(
            id = id,
            name = displayName,
            nickname = nickName?.ifBlank { null },
            pronouns = pronouns?.ifBlank { null },
            email = emails.firstOrNull()?.value,
            emails = emails,
            phones = phones,
            address = address,
            work = work,
            dates = dates,
            socials = socials,
            notes = notes?.ifBlank { null },
            avatar = avatar?.ifBlank { null },
            profile = ContactProfileSerialization.parse(root.opt(CONTACT_PROFILE_PROP)),
            attachments = attachments,
            addressBookId = addressBookId,
            archived = archived,
            raw = raw,
            ciphertext = ciphertext,
            paddedSize = paddedSize,
            createdAt = created,
            updatedAt = updated,
        )
    }

    fun serializeAddressBook(name: String, previousRaw: String? = null): String {
        val root = JSONObject()
        root.put("@type", "AddressBook")
        root.put("version", PAYLOAD_SCHEMA_VERSION)
        root.put("name", name.trim())
        return mergePayload(previousRaw, root, ADDRESS_BOOK_KEYS)
    }

    fun parseAddressBook(id: String, raw: String): AddressBook {
        if (id == DEFAULT_ADDRESS_BOOK_ID) {
            return AddressBook(id = id, name = DEFAULT_ADDRESS_BOOK_NAME, raw = raw)
        }
        val name = try {
            val root = JSONObject(raw)
            root.optString("name", "Untitled Address Book").trim().ifEmpty { "Untitled Address Book" }
        } catch (_: Exception) {
            "Untitled Address Book"
        }
        return AddressBook(id = id, name = name, raw = raw)
    }
}
