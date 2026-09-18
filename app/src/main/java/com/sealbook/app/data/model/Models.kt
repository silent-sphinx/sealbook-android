package com.sealbook.app.data.model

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

data class ContactDraft(
    val name: String = "",
    val nickname: String? = null,
    val emails: List<ContactChannel> = listOf(ContactChannel(kind = ChannelKind.HOME)),
    val phones: List<ContactChannel> = listOf(ContactChannel(kind = ChannelKind.MOBILE)),
    val address: ContactAddress? = null,
    val work: List<ContactWork> = emptyList(),
    val addressBookId: String = DEFAULT_ADDRESS_BOOK_ID,
)

data class Contact(
    val id: String,
    val name: String,
    val nickname: String? = null,
    val email: String? = null,
    val emails: List<ContactChannel> = emptyList(),
    val phones: List<ContactChannel> = emptyList(),
    val address: ContactAddress? = null,
    val work: List<ContactWork> = emptyList(),
    val addressBookId: String = DEFAULT_ADDRESS_BOOK_ID,
    val raw: String = "",
)

data class AddressBook(
    val id: String,
    val name: String,
)

const val DEFAULT_ADDRESS_BOOK_ID = "00000000-0000-0000-0000-000000000001"
const val DEFAULT_ADDRESS_BOOK_NAME = "Default Address Book"
const val JSCONTACT_CONTENT_TYPE = "application/jscontact+json"
const val ADDRESS_BOOK_CONTENT_TYPE = "application/sealbook.addressbook+json"
const val ADDRESS_BOOK_ID_PROP = "sealbook:addressBookId"
