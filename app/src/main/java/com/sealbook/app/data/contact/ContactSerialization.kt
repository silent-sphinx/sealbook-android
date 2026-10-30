package com.sealbook.app.data.contact

import com.sealbook.app.data.model.*
import uniffi.sealbook_core.CoreAddressBookDraft
import uniffi.sealbook_core.CoreChannelKind
import uniffi.sealbook_core.CoreContact
import uniffi.sealbook_core.CoreContactAddress
import uniffi.sealbook_core.CoreContactChannel
import uniffi.sealbook_core.CoreContactDate
import uniffi.sealbook_core.CoreContactDateKind
import uniffi.sealbook_core.CoreContactDraft
import uniffi.sealbook_core.CoreContactSocial
import uniffi.sealbook_core.CoreContactWork
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.addressBookParse
import uniffi.sealbook_core.addressBookWrite
import uniffi.sealbook_core.contactParse
import uniffi.sealbook_core.contactWrite
import java.time.Instant

/**
 * The wire form of a contact card and an address book.
 *
 * This is the plaintext inside the sealed envelope, shared with every other
 * client, and the one layer with no server check behind it. Both the writer and
 * the reader are `sealbook-core`'s as of the client unification's phase 8, so the
 * owned key set, the trimming, the kind of an unmarked channel, the entries the
 * editor cannot show and the omit-rather-than-null rule are one implementation
 * rather than three. What stays here is this app's view model, whose rows carry
 * ids the payload does not.
 */
object ContactSerialization {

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

    fun serializeCard(draft: ContactDraft): String =
        contactWrite(coreDraftOf(draft), Instant.now().toString())

    /** This app's view model as core's draft: the row ids go, the rest stays. */
    fun coreDraftOf(draft: ContactDraft): CoreContactDraft =
        CoreContactDraft(
            name = if (draft.derivedName != null && draft.name == draft.derivedName) "" else draft.name,
            nickname = draft.nickname,
            pronouns = draft.pronouns,
            emails = draft.emails.map(::channelTo),
            phones = draft.phones.map(::channelTo),
            address = draft.address?.let {
                CoreContactAddress(
                    street1 = it.street1,
                    street2 = it.street2,
                    locality = it.locality,
                    region = it.region,
                    postcode = it.postcode,
                    country = it.country,
                )
            },
            work = draft.work.map { CoreContactWork(organization = it.organization, title = it.title, extra = it.extra) },
            dates = draft.dates.map {
                CoreContactDate(
                    kind = when (it.kind) {
                        ContactDateKind.BIRTHDAY -> CoreContactDateKind.BIRTHDAY
                        ContactDateKind.ANNIVERSARY -> CoreContactDateKind.ANNIVERSARY
                        ContactDateKind.CUSTOM -> CoreContactDateKind.CUSTOM
                    },
                    label = it.label,
                    date = it.date,
                    extra = it.extra,
                )
            },
            socials = draft.socials.map { CoreContactSocial(platform = it.platform, handle = it.handle, extra = it.extra) },
            notes = draft.notes,
            avatar = draft.avatar,
            profile = draft.profile?.let(ContactProfileSerialization::toCore),
            attachments = draft.attachments.map(::attachmentTo),
            addressBookId = draft.addressBookId,
            archived = draft.archived,
            createdAt = draft.createdAt,
            raw = draft.raw,
        )

    /** Core's draft as a view model; the rows take fresh ids. */
    fun draftOfCore(draft: CoreContactDraft) = ContactDraft(
        name = draft.name,
        nickname = draft.nickname,
        pronouns = draft.pronouns,
        emails = draft.emails.map(::channelFrom),
        phones = draft.phones.map(::channelFrom),
        address = draft.address?.let {
            ContactAddress(
                street1 = it.street1,
                street2 = it.street2,
                locality = it.locality,
                region = it.region,
                postcode = it.postcode,
                country = it.country,
            )
        },
        work = draft.work.map { ContactWork(organization = it.organization, title = it.title, extra = it.extra) },
        dates = draft.dates.map {
            ContactDate(
                kind = when (it.kind) {
                    CoreContactDateKind.BIRTHDAY -> ContactDateKind.BIRTHDAY
                    CoreContactDateKind.ANNIVERSARY -> ContactDateKind.ANNIVERSARY
                    CoreContactDateKind.CUSTOM -> ContactDateKind.CUSTOM
                },
                label = it.label,
                date = it.date,
                extra = it.extra,
            )
        },
        socials = draft.socials.map { ContactSocial(platform = it.platform, handle = it.handle, extra = it.extra) },
        notes = draft.notes,
        avatar = draft.avatar,
        profile = draft.profile?.let(ContactProfileSerialization::fromCore),
        addressBookId = draft.addressBookId,
        createdAt = draft.createdAt,
    )

    fun parseCard(id: String, raw: String, ciphertext: String = "", paddedSize: Long = 0L): Contact {
        val card = contactParse(id, raw)
        return contactFrom(card, ciphertext, paddedSize)
    }

    private fun contactFrom(card: CoreContact, ciphertext: String, paddedSize: Long): Contact {
        val emails = card.emails.map(::channelFrom)
        return Contact(
            id = card.id,
            name = card.displayName,
            nickname = card.nickname,
            pronouns = card.pronouns,
            email = emails.firstOrNull()?.value,
            emails = emails,
            phones = card.phones.map(::channelFrom),
            address = card.address?.let {
                ContactAddress(
                    street1 = it.street1,
                    street2 = it.street2,
                    locality = it.locality,
                    region = it.region,
                    postcode = it.postcode,
                    country = it.country,
                )
            },
            work = card.work.map { ContactWork(organization = it.organization, title = it.title, extra = it.extra) },
            dates = card.dates.map {
                ContactDate(
                    kind = when (it.kind) {
                        CoreContactDateKind.BIRTHDAY -> ContactDateKind.BIRTHDAY
                        CoreContactDateKind.ANNIVERSARY -> ContactDateKind.ANNIVERSARY
                        CoreContactDateKind.CUSTOM -> ContactDateKind.CUSTOM
                    },
                    label = it.label,
                    date = it.date,
                    extra = it.extra,
                )
            },
            socials = card.socials.map { ContactSocial(platform = it.platform, handle = it.handle, extra = it.extra) },
            notes = card.notes,
            avatar = card.avatar,
            profile = card.profile?.let(ContactProfileSerialization::fromCore),
            attachments = card.attachments.map(::attachmentFrom),
            addressBookId = card.addressBookId,
            archived = card.archived,
            raw = card.raw,
            ciphertext = ciphertext,
            paddedSize = paddedSize,
            createdAt = card.createdAt,
            updatedAt = card.updatedAt,
            derivedName = if (card.name.isEmpty()) card.displayName else null,
            readable = card.readable,
        )
    }

    private fun channelTo(channel: ContactChannel) = CoreContactChannel(
        kind = when (channel.kind) {
            ChannelKind.WORK -> CoreChannelKind.WORK
            ChannelKind.HOME -> CoreChannelKind.HOME
            ChannelKind.MOBILE -> CoreChannelKind.MOBILE
            ChannelKind.CUSTOM -> CoreChannelKind.CUSTOM
        },
        label = channel.label,
        value = channel.value,
        extra = channel.extra,
    )

    private fun channelFrom(channel: CoreContactChannel) = ContactChannel(
        kind = when (channel.kind) {
            CoreChannelKind.WORK -> ChannelKind.WORK
            CoreChannelKind.HOME -> ChannelKind.HOME
            CoreChannelKind.MOBILE -> ChannelKind.MOBILE
            CoreChannelKind.CUSTOM -> ChannelKind.CUSTOM
        },
        label = channel.label,
        value = channel.value,
        extra = channel.extra,
    )

    private fun attachmentTo(attachment: ContactAttachment) = CoreNoteAttachment(
        id = attachment.id,
        filename = attachment.filename,
        mimeType = attachment.mimeType,
        byteSize = attachment.byteSize.toULong(),
        width = attachment.width?.toUInt(),
        height = attachment.height?.toUInt(),
        adk = attachment.adk,
        contentHash = attachment.contentHash,
        chunkSize = attachment.chunkSize.toUInt(),
        chunkCount = attachment.chunkCount.toUInt(),
        displayWidth = attachment.displayWidth?.toUInt(),
        thumbnail = attachment.thumbnail,
        extra = attachment.extra,
    )

    private fun attachmentFrom(attachment: CoreNoteAttachment) = ContactAttachment(
        id = attachment.id,
        filename = attachment.filename,
        mimeType = attachment.mimeType,
        byteSize = attachment.byteSize.toLong(),
        width = attachment.width?.toInt(),
        height = attachment.height?.toInt(),
        adk = attachment.adk,
        contentHash = attachment.contentHash,
        chunkSize = attachment.chunkSize.toInt(),
        chunkCount = attachment.chunkCount.toInt(),
        displayWidth = attachment.displayWidth?.toInt(),
        thumbnail = attachment.thumbnail,
        extra = attachment.extra,
    )

    fun serializeAddressBook(name: String, previousRaw: String? = null): String =
        addressBookWrite(CoreAddressBookDraft(name = name, raw = previousRaw))

    fun parseAddressBook(id: String, raw: String): AddressBook {
        val book = addressBookParse(id, raw)
        return AddressBook(id = book.id, name = book.name, raw = book.raw)
    }
}
