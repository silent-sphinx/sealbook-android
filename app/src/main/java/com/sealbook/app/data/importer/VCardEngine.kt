package com.sealbook.app.data.importer

import com.sealbook.app.data.model.*
import java.util.UUID

object VCardEngine {

    private fun unescapeVCard(v: String): String =
        v.replace("\\n", "\n", ignoreCase = true)
            .replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\\\", "\\")
            .trim()

    private fun escapeVCard(v: String): String =
        v.replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace("\r\n", "\\n")
            .replace("\n", "\\n")

    private fun normalizeDate(raw: String): String {
        val clean = raw.trim()
        if (clean.matches(Regex("^\\d{8}$"))) {
            return "${clean.substring(0, 4)}-${clean.substring(4, 6)}-${clean.substring(6, 8)}"
        }
        return clean
    }

    private data class ParsedProp(
        val name: String,
        val params: Map<String, String>,
        val value: String
    )

    private fun parseLine(raw: String): ParsedProp? {
        val colonIdx = raw.indexOf(':')
        if (colonIdx == -1) return null

        val left = raw.substring(0, colonIdx)
        val value = raw.substring(colonIdx + 1)

        val parts = left.split(';')
        val name = parts[0].trim().uppercase()
        val params = mutableMapOf<String, String>()

        for (i in 1 until parts.size) {
            val p = parts[i].trim()
            if (p.isEmpty()) continue
            val eqIdx = p.indexOf('=')
            if (eqIdx != -1) {
                val k = p.substring(0, eqIdx).trim().uppercase()
                val v = p.substring(eqIdx + 1).trim()
                params[k] = v
            } else {
                params[p.uppercase()] = "true"
            }
        }

        return ParsedProp(name, params, value)
    }

    fun parseVCard(text: String, targetAddressBookId: String): List<ContactDraft> {
        val unfolded = text.replace(Regex("\r?\n[ \t]"), "")
        val lines = unfolded.split(Regex("\r?\n"))

        val contacts = mutableListOf<ContactDraft>()
        var inCard = false
        var currentLines = mutableListOf<ParsedProp>()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            if (trimmed.equals("BEGIN:VCARD", ignoreCase = true)) {
                inCard = true
                currentLines = mutableListOf()
                continue
            }

            if (trimmed.equals("END:VCARD", ignoreCase = true)) {
                if (inCard && currentLines.isNotEmpty()) {
                    buildContactFromProps(currentLines, targetAddressBookId)?.let {
                        contacts.add(it)
                    }
                }
                inCard = false
                currentLines = mutableListOf()
                continue
            }

            if (inCard) {
                parseLine(trimmed)?.let { currentLines.add(it) }
            }
        }

        if (contacts.isEmpty() && currentLines.isNotEmpty()) {
            buildContactFromProps(currentLines, targetAddressBookId)?.let {
                contacts.add(it)
            }
        }

        return contacts
    }

    private fun buildContactFromProps(
        props: List<ParsedProp>,
        targetAddressBookId: String
    ): ContactDraft? {
        var name: String? = null
        var nickname: String? = null
        var pronouns: String? = null
        val emails = mutableListOf<ContactChannel>()
        val phones = mutableListOf<ContactChannel>()
        var street: String? = null
        var locality: String? = null
        var region: String? = null
        var postcode: String? = null
        var country: String? = null
        var organization: String? = null
        var title: String? = null
        val dates = mutableListOf<ContactDate>()
        val socials = mutableListOf<ContactSocial>()
        val notesList = mutableListOf<String>()
        var avatar: String? = null

        for (p in props) {
            when (p.name) {
                "FN" -> {
                    val fn = unescapeVCard(p.value)
                    if (fn.isNotBlank() && name == null) {
                        name = fn
                    }
                }
                "N" -> {
                    if (name == null) {
                        val nParts = p.value.split(';').map { unescapeVCard(it) }
                        val last = nParts.getOrNull(0) ?: ""
                        val first = nParts.getOrNull(1) ?: ""
                        val combined = "$first $last".trim()
                        if (combined.isNotBlank()) {
                            name = combined
                        }
                    }
                }
                "NICKNAME" -> {
                    nickname = unescapeVCard(p.value).ifBlank { null }
                }
                "X-PRONOUNS", "PRONOUNS" -> {
                    pronouns = unescapeVCard(p.value).ifBlank { null }
                }
                "EMAIL" -> {
                    val addr = unescapeVCard(p.value)
                    if (addr.isNotBlank()) {
                        val typeParam = (p.params["TYPE"] ?: "").uppercase()
                        val kind = when {
                            typeParam.contains("WORK") -> ChannelKind.WORK
                            typeParam.contains("HOME") -> ChannelKind.HOME
                            typeParam.contains("CELL") || typeParam.contains("MOBILE") -> ChannelKind.MOBILE
                            else -> ChannelKind.HOME
                        }
                        emails.add(ContactChannel(kind = kind, value = addr))
                    }
                }
                "TEL" -> {
                    val num = unescapeVCard(p.value)
                    if (num.isNotBlank()) {
                        val typeParam = (p.params["TYPE"] ?: "").uppercase()
                        val kind = when {
                            typeParam.contains("WORK") -> ChannelKind.WORK
                            typeParam.contains("HOME") -> ChannelKind.HOME
                            typeParam.contains("CELL") || typeParam.contains("MOBILE") -> ChannelKind.MOBILE
                            else -> ChannelKind.MOBILE
                        }
                        phones.add(ContactChannel(kind = kind, value = num))
                    }
                }
                "ADR" -> {
                    val adrParts = p.value.split(';').map { unescapeVCard(it) }
                    val st = adrParts.getOrNull(2)?.ifBlank { null }
                    val loc = adrParts.getOrNull(3)?.ifBlank { null }
                    val reg = adrParts.getOrNull(4)?.ifBlank { null }
                    val pc = adrParts.getOrNull(5)?.ifBlank { null }
                    val ctry = adrParts.getOrNull(6)?.ifBlank { null }

                    if (st != null || loc != null || reg != null || pc != null || ctry != null) {
                        street = st
                        locality = loc
                        region = reg
                        postcode = pc
                        country = ctry
                    }
                }
                "ORG" -> {
                    val orgParts = p.value.split(';').map { unescapeVCard(it) }
                    organization = orgParts.firstOrNull()?.let { unescapeVCard(it) }?.ifBlank { null }
                }
                "TITLE" -> {
                    title = unescapeVCard(p.value).ifBlank { null }
                }
                "BDAY" -> {
                    val dateVal = normalizeDate(unescapeVCard(p.value))
                    if (dateVal.isNotBlank()) {
                        dates.add(ContactDate(kind = ContactDateKind.BIRTHDAY, date = dateVal))
                    }
                }
                "ANNIVERSARY", "X-ANNIVERSARY" -> {
                    val dateVal = normalizeDate(unescapeVCard(p.value))
                    if (dateVal.isNotBlank()) {
                        dates.add(ContactDate(kind = ContactDateKind.ANNIVERSARY, date = dateVal))
                    }
                }
                "X-DATE" -> {
                    val dateVal = normalizeDate(unescapeVCard(p.value))
                    if (dateVal.isNotBlank()) {
                        val label = p.params["LABEL"] ?: p.params["TYPE"] ?: "Event"
                        dates.add(
                            ContactDate(
                                kind = ContactDateKind.CUSTOM,
                                label = unescapeVCard(label).ifBlank { null },
                                date = dateVal,
                            )
                        )
                    }
                }
                "X-SOCIALPROFILE" -> {
                    val handle = unescapeVCard(p.value).ifBlank { null }
                    if (handle != null) {
                        val svc = (p.params["TYPE"] ?: "x").lowercase()
                        socials.add(ContactSocial(platform = svc, handle = handle))
                    }
                }
                "NOTE" -> {
                    val noteVal = unescapeVCard(p.value)
                    if (noteVal.isNotBlank()) {
                        notesList.add(noteVal)
                    }
                }
                "PHOTO" -> {
                    val valStr = p.value.trim()
                    if (valStr.startsWith("data:", ignoreCase = true)) {
                        avatar = valStr
                    } else if (p.params["ENCODING"]?.equals("b", ignoreCase = true) == true ||
                        p.params["ENCODING"]?.equals("base64", ignoreCase = true) == true
                    ) {
                        val imgType = p.params["TYPE"]?.lowercase() ?: "jpeg"
                        avatar = "data:image/$imgType;base64,$valStr"
                    } else if (valStr.startsWith("http://", ignoreCase = true) || valStr.startsWith("https://", ignoreCase = true)) {
                        avatar = valStr
                    }
                }
            }
        }

        val finalName = name?.trim()?.ifEmpty { null } ?: "Untitled"
        val addressObj = if (street != null || locality != null || region != null || postcode != null || country != null) {
            ContactAddress(
                street1 = street,
                locality = locality,
                region = region,
                postcode = postcode,
                country = country
            )
        } else null

        val workList = if (!organization.isNullOrBlank() || !title.isNullOrBlank()) {
            listOf(ContactWork(organization = organization ?: "", title = title))
        } else emptyList()

        return ContactDraft(
            name = finalName,
            nickname = nickname,
            pronouns = pronouns,
            emails = if (emails.isNotEmpty()) emails else listOf(ContactChannel(kind = ChannelKind.HOME)),
            phones = if (phones.isNotEmpty()) phones else listOf(ContactChannel(kind = ChannelKind.MOBILE)),
            address = addressObj,
            work = workList,
            dates = dates,
            socials = socials,
            notes = if (notesList.isNotEmpty()) notesList.joinToString("\n\n") else null,
            avatar = avatar,
            addressBookId = resolveAddressBookId(targetAddressBookId)
        )
    }

    fun serializeVCard(contacts: List<Contact>): String {
        val sb = StringBuilder()
        for (c in contacts) {
            sb.append("BEGIN:VCARD\r\n")
            sb.append("VERSION:3.0\r\n")
            sb.append("PRODID:-//Sealbook//EN\r\n")

            sb.append("FN:").append(escapeVCard(c.name)).append("\r\n")

            val parts = c.name.trim().split(Regex("\\s+"))
            val first = parts.firstOrNull() ?: ""
            val last = if (parts.size > 1) parts.subList(1, parts.size).joinToString(" ") else ""
            sb.append("N:").append(escapeVCard(last)).append(";")
                .append(escapeVCard(first)).append(";;;\r\n")

            if (!c.nickname.isNullOrBlank()) {
                sb.append("NICKNAME:").append(escapeVCard(c.nickname)).append("\r\n")
            }
            if (!c.pronouns.isNullOrBlank()) {
                sb.append("X-PRONOUNS:").append(escapeVCard(c.pronouns)).append("\r\n")
            }

            for (e in c.emails) {
                if (e.value.isNotBlank()) {
                    val t = when (e.kind) {
                        ChannelKind.WORK -> "WORK"
                        ChannelKind.HOME -> "HOME"
                        ChannelKind.MOBILE -> "CELL"
                        ChannelKind.CUSTOM -> e.label?.uppercase()?.ifBlank { "INTERNET" } ?: "INTERNET"
                    }
                    sb.append("EMAIL;TYPE=").append(t).append(":").append(escapeVCard(e.value)).append("\r\n")
                }
            }

            for (p in c.phones) {
                if (p.value.isNotBlank()) {
                    val t = when (p.kind) {
                        ChannelKind.WORK -> "WORK"
                        ChannelKind.HOME -> "HOME"
                        ChannelKind.MOBILE -> "CELL"
                        ChannelKind.CUSTOM -> p.label?.uppercase()?.ifBlank { "VOICE" } ?: "VOICE"
                    }
                    sb.append("TEL;TYPE=").append(t).append(":").append(escapeVCard(p.value)).append("\r\n")
                }
            }

            c.address?.let { a ->
                val streets = listOfNotNull(a.street1, a.street2).joinToString(", ")
                sb.append("ADR;TYPE=HOME:;;")
                    .append(escapeVCard(streets)).append(";")
                    .append(escapeVCard(a.locality ?: "")).append(";")
                    .append(escapeVCard(a.region ?: "")).append(";")
                    .append(escapeVCard(a.postcode ?: "")).append(";")
                    .append(escapeVCard(a.country ?: "")).append("\r\n")
            }

            c.work.firstOrNull()?.let { w ->
                if (w.organization.isNotBlank()) {
                    sb.append("ORG:").append(escapeVCard(w.organization)).append("\r\n")
                }
                if (!w.title.isNullOrBlank()) {
                    sb.append("TITLE:").append(escapeVCard(w.title)).append("\r\n")
                }
            }

            for (d in c.dates) {
                if (d.date.isNotBlank()) {
                    when (d.kind) {
                        ContactDateKind.BIRTHDAY -> sb.append("BDAY:").append(escapeVCard(d.date)).append("\r\n")
                        ContactDateKind.ANNIVERSARY -> sb.append("ANNIVERSARY:").append(escapeVCard(d.date)).append("\r\n")
                        ContactDateKind.CUSTOM -> sb.append("X-DATE;LABEL=").append(escapeVCard(d.label ?: "Event"))
                            .append(":").append(escapeVCard(d.date)).append("\r\n")
                    }
                }
            }

            for (s in c.socials) {
                if (s.handle.isNotBlank()) {
                    sb.append("X-SOCIALPROFILE;TYPE=").append(s.platform.lowercase())
                        .append(":").append(escapeVCard(s.handle)).append("\r\n")
                }
            }

            if (!c.notes.isNullOrBlank()) {
                sb.append("NOTE:").append(escapeVCard(c.notes)).append("\r\n")
            }

            if (!c.avatar.isNullOrBlank()) {
                val av = c.avatar
                if (av.startsWith("data:image/", ignoreCase = true)) {
                    val commaIdx = av.indexOf(',')
                    if (commaIdx != -1) {
                        val header = av.substring(0, commaIdx)
                        val b64 = av.substring(commaIdx + 1)
                        val imgType = if (header.contains("png", ignoreCase = true)) "PNG" else "JPEG"
                        sb.append("PHOTO;ENCODING=b;TYPE=").append(imgType).append(":").append(b64).append("\r\n")
                    }
                } else if (av.startsWith("http://", ignoreCase = true) || av.startsWith("https://", ignoreCase = true)) {
                    sb.append("PHOTO;VALUE=uri:").append(av).append("\r\n")
                }
            }

            sb.append("END:VCARD\r\n")
        }
        return sb.toString()
    }
}
