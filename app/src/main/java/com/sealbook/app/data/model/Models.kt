package com.sealbook.app.data.model

import org.json.JSONObject

data class DeviceState(
    val server: String,
    val username: String,
    val accountId: String,
    val collectionId: String,
    val deviceId: String,
    val sessionToken: String? = null,
    val hpkeSk: String,
    val mldsaSeed: String,
    val ed25519Sk: String,
    /**
     * The newest device roster this device has accepted, with the transcript that
     * identifies it. Sequence 0 means nothing is pinned yet, in which case the
     * next verified roster anchors this device.
     */
    val rosterSeq: ULong = 0uL,
    val rosterTranscript: String = "",
    /** The highest manifest sequence this device has seen. */
    val manifestSeq: ULong = 0uL,
)

/**
 * The two posture flags this device pins for a server across visits: whether it
 * required the post-quantum key exchange, and whether it required devices to
 * prove they hold their keys before a sign-in. A flag that was set when this
 * device last signed in and is now cleared is a downgrade the preflight blocks.
 * Mirrors `PinnedPosture` in sealbook-protocol.
 */
data class PinnedPosture(
    val pqRequired: Boolean,
    val deviceProof: Boolean,
)

/**
 * One signed-in device, and the high-water marks it must never go back on.
 *
 * The pins are mutable and the session is shared by reference, because every
 * client built from it has to see the same marks: a roster or manifest this
 * device has already accepted is the floor for everything it accepts next.
 */
data class Session(
    var state: DeviceState,
    var collectionKey: String,
    var token: String,
    /**
     * The epoch [collectionKey] belongs to. A write seals under the epoch its
     * manifest commits to, so the two cannot be allowed to drift apart.
     */
    var keyEpoch: ULong = 1uL,
) {
    /** The newest roster this session has verified, as wire JSON. */
    var roster: String? = null

    /**
     * The one rotation this account owes before it can be written to: a recovery
     * that enrolled this device without changing the key, or an account that has
     * not moved to the current protocol. The server refuses writes until it
     * happens, and an unmigrated roster owes it whatever the server says.
     */
    var rotationOwed: uniffi.sealbook_core.CoreRotationOwed? = null

    /** Whether the roster this device last pinned is the migrated marker. */
    var rosterMigrated: Boolean = false

    /** True while the server refuses writes for want of the rotation. */
    val rotationPending: Boolean get() = rotationOwed != null

    /** Core's sentence for the rotation owed, or null when none is. */
    fun rotationOwedMessage(): String? = when (rotationOwed) {
        uniffi.sealbook_core.CoreRotationOwed.RECOVERY -> uniffi.sealbook_core.recoveryPendingMessage()
        uniffi.sealbook_core.CoreRotationOwed.UPGRADE -> uniffi.sealbook_core.upgradePendingMessage()
        null -> null
    }

    /**
     * Whether this session was opened from this device's vault copy rather than
     * against the server. It holds no token and no collection key until
     * [adopt] takes a reconnected one's, so its writes only queue.
     */
    var offline: Boolean = false

    /** Set once the session is locked, so that work it left running cannot store its keys again. */
    @Volatile
    var closed: Boolean = false

    /**
     * Where the vault copy and the queued writes are kept. Wired by whoever owns
     * durable storage, as [persistState] is; unset, they last as long as the
     * process does.
     */
    var offlineStore: com.sealbook.app.data.offline.OfflinePersistence? = null

    /** The drive files kept on this device, wired like [offlineStore]. Unset, each is fetched every time. */
    var driveChunks: com.sealbook.app.data.offline.ChunkCache? = null

    /**
     * Where a moved pin is written so that closing the app cannot rewind it.
     *
     * Wired by whoever owns durable storage. Left unset the pins last only as long
     * as the process does, which is weaker than the protocol expects, so every
     * caller that has storage sets it.
     */
    var persistState: ((DeviceState) -> Unit)? = null

    /**
     * How a re-auth from this session reads and writes the server posture pin,
     * wired by whoever owns durable storage, like [persistState]. Left unset, an
     * account change from this session does not enforce the pin, so every caller
     * that has storage sets them.
     */
    var loadServerPosture: ((String) -> PinnedPosture?)? = null
    var saveServerPosture: ((String, PinnedPosture) -> Unit)? = null

    /**
     * How a re-auth from this session reads and writes the server certificate
     * pin, wired by whoever owns durable storage, like [loadServerPosture].
     */
    var loadServerCert: ((String) -> String?)? = null
    var saveServerCert: ((String, String) -> Unit)? = null
    var forgetServerCert: ((String) -> Unit)? = null
    var hasChosenCa: ((String) -> Boolean)? = null

    fun updateState(next: DeviceState) {
        state = next
        persistState?.invoke(next)
    }

    /** Takes a fresh login's credentials, so everything holding this session reconnects. */
    fun adopt(fresh: Session) {
        collectionKey = fresh.collectionKey
        token = fresh.token
        keyEpoch = fresh.keyEpoch
        roster = fresh.roster
        rotationOwed = fresh.rotationOwed
        rosterMigrated = fresh.rosterMigrated
        updateState(fresh.state)
        offline = false
    }
}

enum class ChannelKind { WORK, HOME, MOBILE, CUSTOM }

data class ContactChannel(
    val id: String = java.util.UUID.randomUUID().toString(),
    val kind: ChannelKind = ChannelKind.HOME,
    val label: String? = null,
    val value: String = "",    val extra: String? = null,
)

/** A workplace or an address held over a span of time. */
interface Period {
    val start: String?
    val end: String?
    val current: Boolean

    /** Not finished: current, or with no finish date. */
    val isOngoing: Boolean get() = current || end.isNullOrBlank()
}

/** `kind` is HOME, WORK or CUSTOM; the editor does not offer MOBILE. */
data class ContactAddress(
    val id: String = java.util.UUID.randomUUID().toString(),
    val kind: ChannelKind = ChannelKind.HOME,
    val label: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    val locality: String? = null,
    val region: String? = null,
    val postcode: String? = null,
    val country: String? = null,
    /** When they moved in, as a partial ISO date. */
    override val start: String? = null,
    override val end: String? = null,
    override val current: Boolean = false,
    val extra: String? = null,
) : Period {
    /** The lines that hold text, in the order an envelope puts them. */
    val lines: List<String>
        get() = listOf(street1, street2, locality, region, postcode, country)
            .mapNotNull { it?.trim()?.ifBlank { null } }
}

data class ContactWork(
    val id: String = java.util.UUID.randomUUID().toString(),
    val organization: String = "",
    val title: String? = null,
    /** Partial ISO dates (`YYYY`, `YYYY-MM`, `YYYY-MM-DD`). */
    override val start: String? = null,
    override val end: String? = null,
    override val current: Boolean = false,
    val note: String? = null,
    val extra: String? = null,
) : Period

enum class ContactDateKind { BIRTHDAY, ANNIVERSARY, CUSTOM }

data class ContactDate(
    val id: String = java.util.UUID.randomUUID().toString(),
    val kind: ContactDateKind = ContactDateKind.BIRTHDAY,
    val label: String? = null,
    val date: String = "",    val extra: String? = null,
)

data class ContactSocial(
    val id: String = java.util.UUID.randomUUID().toString(),
    val platform: String = "x",
    val handle: String = "",    val extra: String? = null,
)

data class ContactAttachment(
    val id: String,
    val filename: String,
    val mimeType: String,
    val byteSize: Long,
    val width: Int? = null,
    val height: Int? = null,
    val adk: String,
    val contentHash: String,
    val chunkSize: Int,
    val chunkCount: Int,
    val displayWidth: Int? = null,
    val thumbnail: String? = null,
    /**
     * Whatever else the stored entry carried, as a JSON object. Nothing here
     * reads it; it rides along so a save puts back a key a newer build added.
     */
    val extra: String = "{}",
)

data class ContactDraft(
    val name: String = "",
    val nickname: String? = null,
    val pronouns: String? = null,
    val emails: List<ContactChannel> = listOf(ContactChannel(kind = ChannelKind.HOME)),
    val phones: List<ContactChannel> = listOf(ContactChannel(kind = ChannelKind.MOBILE)),
    val addresses: List<ContactAddress> = emptyList(),
    val work: List<ContactWork> = emptyList(),
    val dates: List<ContactDate> = emptyList(),
    val socials: List<ContactSocial> = emptyList(),
    val notes: String? = null,
    val avatar: String? = null,
    val profile: ContactProfile? = null,
    val attachments: List<ContactAttachment> = emptyList(),
    val addressBookId: String = DEFAULT_ADDRESS_BOOK_ID,
    /**
     * Out of its address book and the contact list, into the archive the book
     * sheet reaches on its own, with the card left in the vault untouched. `addressBookId` is kept rather than cleared, so restoring puts
     * the contact back where it was.
     */
    val archived: Boolean = false,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    /**
     * Set on a card that stores no name, to the name the list showed for it. A
     * save that finds `name` unchanged writes no name rather than the derived
     * one, which is how a nameless card used to be named by being saved.
     */
    val derivedName: String? = null,
    /** False for a payload from a schema major this build may read but not write. */
    val readable: Boolean = true,
    /** The payload this draft came from, which a save merges onto. */
    val raw: String? = null,
)

data class Contact(
    val id: String,
    val name: String,
    val nickname: String? = null,
    val pronouns: String? = null,
    val email: String? = null,
    val emails: List<ContactChannel> = emptyList(),
    val phones: List<ContactChannel> = emptyList(),
    val addresses: List<ContactAddress> = emptyList(),
    val work: List<ContactWork> = emptyList(),
    val dates: List<ContactDate> = emptyList(),
    val socials: List<ContactSocial> = emptyList(),
    val notes: String? = null,
    val avatar: String? = null,
    val profile: ContactProfile? = null,
    val attachments: List<ContactAttachment> = emptyList(),
    val addressBookId: String = DEFAULT_ADDRESS_BOOK_ID,
    val archived: Boolean = false,
    val raw: String = "",
    val ciphertext: String = "",
    val paddedSize: Long = 0L,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val derivedName: String? = null,
    val readable: Boolean = true,
) {
    fun toDraft(): ContactDraft = ContactDraft(
        name = name,
        nickname = nickname,
        pronouns = pronouns,
        emails = if (emails.isNotEmpty()) emails else listOf(ContactChannel(kind = ChannelKind.HOME)),
        phones = if (phones.isNotEmpty()) phones else listOf(ContactChannel(kind = ChannelKind.MOBILE)),
        addresses = addresses,
        work = work,
        dates = dates,
        socials = socials,
        notes = notes,
        avatar = avatar,
        profile = profile,
        attachments = attachments,
        addressBookId = addressBookId,
        archived = archived,
        createdAt = createdAt,
        updatedAt = updatedAt,
        derivedName = derivedName,
        readable = readable,
        raw = raw.ifEmpty { null },
    )
}

data class AddressBook(
    val id: String,
    val name: String,
    /** Set by the web client. This app only carries it. */
    val archived: Boolean = false,
    /** Left out of the all-contacts view; still listed and searchable. */
    val hideFromAll: Boolean = false,
    /** Explicit colour; null means one derived from the id. */
    val color: String? = null,
    val raw: String = "",
)

enum class RecurrenceFrequency { DAILY, WEEKLY, MONTHLY, YEARLY }

/**
 * Which occurrence of a weekday within a month a monthly rule lands on, as in
 * "the third Tuesday". `ordinal` is 1-5 and `weekday` is 0 (Sunday) to 6.
 */
data class NthWeekday(
    val ordinal: Int,
    val weekday: Int,
    /** Keys of the stored entry this build does not write, as JSON. */
    val extra: String? = null,
)

/**
 * A repeat rule, in the shape the protocol stores it.
 *
 * Deliberately narrower than an RFC 5545 RRULE: it carries what the clients can
 * all agree on and render identically. An imported rule beyond this is reduced
 * to the closest thing here, or dropped, rather than stored as text no other
 * client would honour.
 */
data class RecurrenceRule(
    val frequency: RecurrenceFrequency,
    val interval: Int? = null,
    /** Inclusive last day, as `YYYY-MM-DD`. */
    val until: String? = null,
    val count: Int? = null,
    /** 0 (Sunday) to 6, for weekly rules. */
    val weekdays: List<Int>? = null,
    val dayOfMonth: Int? = null,
    val nthWeekday: NthWeekday? = null,
    /** Keys of the stored rule this build does not write, as JSON. */
    val extra: String? = null,
)

/**
 * One stored event.
 *
 * `start` and `end` carry the all-day distinction in their own shape, as the
 * other clients store them: a timed event is a UTC instant (`2026-10-01T09:00:00Z`)
 * and an all-day event is a plain local date (`2026-10-01`) whose `end` is
 * **inclusive**. `timezone` is the zone the timed instant was composed in, so an
 * event keeps its wall-clock time when the device moves.
 */
data class CalendarEvent(
    val id: String,
    val title: String = "",
    val start: String = "",
    val end: String? = null,
    val notes: String? = null,
    val location: String? = null,
    val participants: List<String> = emptyList(),
    val timezone: String? = null,
    val calendarId: String? = null,
    val recurrence: RecurrenceRule? = null,
    /**
     * The stored repeat rule core could not name, as JSON. Nothing in the app
     * reads it; it rides through a save so the writer puts it back, which is
     * what this client used to drop: a series written by a newer build became a
     * single event on every device after one edit from the phone.
     */
    val unreadableRecurrence: String? = null,
    val alerts: List<EventAlert> = emptyList(),
    /** Stored reminders core could not read, carried through a save as [unreadableRecurrence] is. */
    val unreadableAlerts: List<String> = emptyList(),
    /** False for a payload from a schema major this build may read but not write. */
    val readable: Boolean = true,
    /** The payload this event came from, which a save merges onto. */
    val raw: String? = null,
)

/**
 * Counted back from a timed start, or from local midnight on an all-day
 * event's first day, so -540 is 09:00 on the day.
 */
data class EventAlert(
    val minutesBefore: Int,
    val extra: String? = null,
)

data class Calendar(
    val id: String,
    val name: String,
    val color: String = DEFAULT_CALENDAR_COLOR,
    val favorite: Boolean = false,
    /**
     * Put away: out of the calendar list and the event pickers, and off the grid
     * unless it is switched on for a look, with its events left in the vault
     * untouched. A calendar is archived instead of deleted when its events are
     * worth keeping but not worth seeing every day.
     */
    val archived: Boolean = false,
    /** Left off the grid; still listed and searchable. Stored, so every device agrees. */
    val hideFromAll: Boolean = false,
    /** False for a payload from a schema major this build may read but not write. */
    val readable: Boolean = true,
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

/**
 * The calendar every account has, reserved under a fixed id by
 * `sealbook-protocol` so each client recognises the one the others created.
 * Renaming it does not make it an ordinary calendar: the id is the identity.
 */
const val DEFAULT_CALENDAR_ID = "00000000-0000-0000-0000-000000000003"
const val DEFAULT_CALENDAR_NAME = "Default Calendar"

/** No book filter at all, as opposed to any particular book's id. */
const val ALL_ADDRESS_BOOKS = "all"

/**
 * The archive, which is a view rather than a stored book: an archived contact
 * keeps its `addressBookId` and carries `sealbook:archived` instead, so nothing
 * has to be moved back on restore.
 */
const val ARCHIVE_VIEW_NAME = "Archived Contacts"
const val UNNAMED_CONTACT_NAME = "Unnamed contact"
const val UNTITLED_EVENT_TITLE = "Untitled event"
const val UNTITLED_CALENDAR_NAME = "Untitled calendar"

/**
 * Colour a calendar starts life with, and the fallback for one stored without a
 * colour. Matches `Accent`, but is duplicated here on purpose: the value is
 * persisted per calendar, so it cannot follow the theme once a calendar exists.
 * Keep the two in step by hand if the accent ever changes.
 */
const val DEFAULT_CALENDAR_COLOR = "#7aa2f7"
const val JSCONTACT_CONTENT_TYPE = "application/jscontact+json"
const val ADDRESS_BOOK_CONTENT_TYPE = "application/sealbook.addressbook+json"
const val ADDRESS_BOOK_ID_PROP = "sealbook:addressBookId"

/** Written only when true, so a reader predating it sees the card it expects. */
const val CONTACT_ARCHIVED_PROP = "sealbook:archived"
const val CALENDAR_CONTENT_TYPE = "application/sealbook.calendar+json"
const val CALENDAR_EVENT_CONTENT_TYPE = "application/sealbook.calendar-event+json"

fun resolveAddressBookId(id: String?): String {
    val trimmed = id?.trim()
    return if (trimmed.isNullOrBlank() || trimmed == "all") DEFAULT_ADDRESS_BOOK_ID else trimmed
}
