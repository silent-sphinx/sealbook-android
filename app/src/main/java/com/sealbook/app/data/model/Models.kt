package com.sealbook.app.data.model

import org.json.JSONObject

data class DeviceState(
    val server: String,
    val username: String,
    val accountId: String,
    val collectionId: String,
    val deviceId: String,
    val sessionToken: String? = null,
    val kdfSalt: String,
    val hpkeSk: String,
    val mldsaSeed: String,
    val ed25519Sk: String,
)

data class Session(
    val state: DeviceState,
    val collectionKey: String,
    val token: String,
)

enum class ChannelKind { WORK, HOME, MOBILE, CUSTOM }

data class ContactChannel(
    val id: String = java.util.UUID.randomUUID().toString(),
    val kind: ChannelKind = ChannelKind.HOME,
    val label: String? = null,
    val value: String = "",
)

data class ContactAddress(
    val street1: String? = null,
    val street2: String? = null,
    val locality: String? = null,
    val region: String? = null,
    val postcode: String? = null,
    val country: String? = null,
)

data class ContactWork(
    val id: String = java.util.UUID.randomUUID().toString(),
    val organization: String = "",
    val title: String? = null,
)

enum class ContactDateKind { BIRTHDAY, ANNIVERSARY, CUSTOM }

data class ContactDate(
    val id: String = java.util.UUID.randomUUID().toString(),
    val kind: ContactDateKind = ContactDateKind.BIRTHDAY,
    val label: String? = null,
    val date: String = "",
)

data class ContactSocial(
    val id: String = java.util.UUID.randomUUID().toString(),
    val platform: String = "x",
    val handle: String = "",
)

data class ContactDraft(
    val name: String = "",
    val nickname: String? = null,
    val pronouns: String? = null,
    val emails: List<ContactChannel> = listOf(ContactChannel(kind = ChannelKind.HOME)),
    val phones: List<ContactChannel> = listOf(ContactChannel(kind = ChannelKind.MOBILE)),
    val address: ContactAddress? = null,
    val work: List<ContactWork> = emptyList(),
    val dates: List<ContactDate> = emptyList(),
    val socials: List<ContactSocial> = emptyList(),
    val notes: String? = null,
    val avatar: String? = null,
    val addressBookId: String = DEFAULT_ADDRESS_BOOK_ID,
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

data class Contact(
    val id: String,
    val name: String,
    val nickname: String? = null,
    val pronouns: String? = null,
    val email: String? = null,
    val emails: List<ContactChannel> = emptyList(),
    val phones: List<ContactChannel> = emptyList(),
    val address: ContactAddress? = null,
    val work: List<ContactWork> = emptyList(),
    val dates: List<ContactDate> = emptyList(),
    val socials: List<ContactSocial> = emptyList(),
    val notes: String? = null,
    val avatar: String? = null,
    val addressBookId: String = DEFAULT_ADDRESS_BOOK_ID,
    val raw: String = "",
    val ciphertext: String = "",
    val paddedSize: Long = 0L,
    val createdAt: String? = null,
    val updatedAt: String? = null,
) {
    fun toDraft(): ContactDraft = ContactDraft(
        name = name,
        nickname = nickname,
        pronouns = pronouns,
        emails = if (emails.isNotEmpty()) emails else listOf(ContactChannel(kind = ChannelKind.HOME)),
        phones = if (phones.isNotEmpty()) phones else listOf(ContactChannel(kind = ChannelKind.MOBILE)),
        address = address,
        work = work,
        dates = dates,
        socials = socials,
        notes = notes,
        avatar = avatar,
        addressBookId = addressBookId,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

data class AddressBook(
    val id: String,
    val name: String,
    val raw: String = "",
)

data class DevicePublic(
    val deviceId: String,
    val mldsaPk: String,
    val ed25519Pk: String,
    val xwingHpkePk: String,
)

const val DEFAULT_ADDRESS_BOOK_ID = "00000000-0000-0000-0000-000000000001"
const val DEFAULT_ADDRESS_BOOK_NAME = "Default Address Book"
const val UNNAMED_CONTACT_NAME = "Unnamed contact"
const val JSCONTACT_CONTENT_TYPE = "application/jscontact+json"
const val ADDRESS_BOOK_CONTENT_TYPE = "application/sealbook.addressbook+json"
const val ADDRESS_BOOK_ID_PROP = "sealbook:addressBookId"
const val CALENDAR_CONTENT_TYPE = "application/sealbook.calendar+json"
const val CALENDAR_EVENT_CONTENT_TYPE = "application/sealbook.calendar-event+json"

fun isCalendarPayload(contentType: String, raw: String): Boolean {
    if (contentType == CALENDAR_CONTENT_TYPE || contentType == CALENDAR_EVENT_CONTENT_TYPE) return true
    return try {
        val type = JSONObject(raw).optString("@type")
        type == "Calendar" || type == "CalendarEvent"
    } catch (_: Exception) {
        false
    }
}

fun resolveAddressBookId(id: String?): String {
    val trimmed = id?.trim()
    return if (trimmed.isNullOrBlank() || trimmed == "all") DEFAULT_ADDRESS_BOOK_ID else trimmed
}
