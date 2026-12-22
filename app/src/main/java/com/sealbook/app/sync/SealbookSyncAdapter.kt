package com.sealbook.app.sync

import android.accounts.Account
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.SyncResult
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import android.util.Base64
import android.util.Log
import com.sealbook.app.data.TrashRules
import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.contact.socialUrl
import com.sealbook.app.data.model.ChannelKind
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactChannel
import com.sealbook.app.data.model.ContactDateKind
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.UNNAMED_CONTACT_NAME
import kotlinx.coroutines.runBlocking
import uniffi.sealbook_core.CorePayloadKind
import com.sealbook.app.data.payload.kindOf
import java.io.IOException

class SealbookSyncAdapter(context: Context, autoInitialize: Boolean) :
    android.content.AbstractThreadedSyncAdapter(context, autoInitialize, false) {

    private class SyncedContact(val contact: Contact, val fingerprint: String)

    private class VaultContacts(val byBook: Map<String, List<SyncedContact>>, val unreadable: Int)

    private class SessionUnavailableException(message: String) : Exception(message)

    /**
     * Syncs the queued books (or all of them, for a run nobody queued) in one
     * run, whichever account Android started it for: the vault is read once,
     * then each book's account is written in turn. The queue lives in
     * [ContactSyncStatus] rather than the sync extras, which Android truncates. The other accounts' queued jobs are cancelled since this run
     * covers them, and one that still fires straight after is skipped.
     */
    override fun onPerformSync(
        account: Account,
        extras: android.os.Bundle,
        authority: String,
        provider: android.content.ContentProviderClient,
        syncResult: SyncResult
    ) {
        val accounts = SealbookContactSources.accountsByBook(context)
        val queued = ContactSyncStatus.queuedBookIds(context).intersect(accounts.keys)
        val targets = if (queued.isEmpty()) accounts else accounts.filterKeys { it in queued }
        if (targets.isEmpty()) return
        val manual = extras.getBoolean(android.content.ContentResolver.SYNC_EXTRAS_MANUAL, false)
        val freshSince = System.currentTimeMillis() - RECENT_SYNC_WINDOW_MS
        if (!manual && ContactSyncStatus.syncedSince(context, targets.keys, freshSince)) return

        targets.values
            .filter { it != account }
            .forEach { android.content.ContentResolver.cancelSync(it, authority) }
        ContactSyncStatus.fetching(context, targets.keys)

        val vault = try {
            if (!SealbookContactSources.hasWriteContactsPermission(context)) {
                throw SecurityException("WRITE_CONTACTS is not granted")
            }
            val sessions = SyncSessionStorage(context)
            val stored = sessions.load() ?: run {
                forgetSession()
                throw SessionUnavailableException("no stored session")
            }
            try {
                runBlocking { fetchContacts(sessionFor(stored, sessions)) }
            } finally {
                // Turned off or signed out during the read, which may have cached the session after that cleared it.
                if (sessions.load() == null) forgetSession()
            }
        } catch (error: Throwable) {
            fail(targets.keys, error, syncResult)
            return
        }

        ContactSyncStatus.queued(context, targets.keys)
        val remaining = targets.keys.toMutableList()
        for ((bookId, bookAccount) in targets) {
            try {
                if (Thread.interrupted()) throw InterruptedException()
                SealbookContactSources.ensureAccountVisible(context, bookAccount)
                val contacts = vault.byBook[bookId].orEmpty()
                ContactSyncStatus.writing(context, bookId, 0, 0)
                val plan = writeAccountContacts(bookAccount, contacts, keepMissing = vault.unreadable > 0) { done, total ->
                    ContactSyncStatus.writing(context, bookId, done, total)
                }
                syncResult.stats.numInserts += plan.inserts.size
                syncResult.stats.numUpdates += plan.updates.size
                syncResult.stats.numDeletes += plan.deletes.size
                syncResult.stats.numSkippedEntries += plan.unchanged
                ContactSyncStatus.finished(
                    context,
                    bookId,
                    count = contacts.size,
                    added = plan.inserts.size,
                    updated = plan.updates.size,
                    removed = plan.deletes.size,
                    unreadable = vault.unreadable,
                )
                remaining.remove(bookId)
            } catch (error: InterruptedException) {
                fail(remaining, error, syncResult)
                return
            } catch (error: Throwable) {
                fail(listOf(bookId), error, syncResult)
                remaining.remove(bookId)
            }
        }
    }

    private fun fail(bookIds: Collection<String>, error: Throwable, syncResult: SyncResult) {
        Log.e(TAG, "Sealbook contact sync failed for ${bookIds.size} address book(s)", error)
        val authFailure = error is SessionUnavailableException ||
            (error is ApiError && (error.status == 401 || error.status == 403))
        if (authFailure) syncResult.stats.numAuthExceptions++ else syncResult.stats.numIoExceptions++
        val message = describe(error)
        bookIds.forEach { ContactSyncStatus.failed(context, it, message) }
    }

    private fun describe(error: Throwable): String = when {
        error is SecurityException -> "Contacts permission was removed. Grant it again to resume syncing."
        error is SessionUnavailableException ->
            "This device's sync session is missing. Open Sealbook and unlock to resume syncing."
        error is ApiError && (error.status == 401 || error.status == 403) ->
            "The server rejected this device's session. Unlock Sealbook to refresh it."
        error is InterruptedException -> "The sync was cancelled before it finished."
        error is IOException || error is ApiError -> "Couldn't reach the server. Android will retry shortly."
        else -> error.message?.takeIf { it.isNotBlank() } ?: "The sync failed for an unknown reason."
    }

    /**
     * Reuses the previous sync's session and vault client while the stored
     * credentials match, so [VaultClient.readAll] walks only the change feed
     * since last time. Every book's account shares one client, so syncing
     * several books opens the vault once. The pins a sync moves are written
     * back through `persistState`, or the next sync could accept a roster this
     * device had already passed.
     */
    private fun sessionFor(stored: Session, sessions: SyncSessionStorage): Session {
        val cached = cachedSession
        if (cached != null &&
            cached.token == stored.token &&
            cached.collectionKey == stored.collectionKey &&
            cached.keyEpoch == stored.keyEpoch
        ) {
            return cached
        }
        stored.persistState = { sessions.replace(stored) }
        cachedSession = stored
        vaultClient = null
        return stored
    }

    private suspend fun fetchContacts(session: Session): VaultContacts {
        val client = vaultClient ?: VaultClient(SealbookApi(), session).also { vaultClient = it }
        val export = client.readAll()
        // A contact in the trash, or in a book that is, leaves the phone too.
        val trashed = TrashRules.hidden(export.objects)
        val fields = ContactSyncFields.load(context)
        val fieldsKey = encodeSyncFields(fields)
        val contacts = mutableListOf<SyncedContact>()
        for (objectValue in export.objects) {
            if (objectValue.contentType != JSCONTACT_CONTENT_TYPE) continue
            if (objectValue.id in trashed) continue
            try {
                val plain = objectValue.payload
                if (kindOf(objectValue.contentType, plain) != CorePayloadKind.CONTACT) continue
                val contact = ContactSerialization.parseCard(
                    objectValue.id,
                    plain,
                    objectValue.ciphertext,
                    objectValue.paddedSize
                )
                // An archived contact is out of its book here too, so it does
                // not linger in the phone's address book after being put away.
                if (!contact.archived && contact.name != UNNAMED_CONTACT_NAME) {
                    contacts += SyncedContact(contact.forPhone(fields), contactFingerprint(plain, fieldsKey))
                }
            } catch (_: Throwable) {
                // Ignore malformed records during a read-only sync.
            }
        }
        return VaultContacts(contacts.groupBy { it.contact.addressBookId }, export.unreadable)
    }

    private fun writeAccountContacts(
        account: Account,
        contacts: List<SyncedContact>,
        keepMissing: Boolean,
        onProgress: (done: Int, total: Int) -> Unit,
    ): ContactSyncPlan<SyncedContact> {
        val resolver = context.contentResolver
        val rawUri = asSyncAdapter(ContactsContract.RawContacts.CONTENT_URI, account)
        val dataUri = asSyncAdapter(ContactsContract.Data.CONTENT_URI, account)
        val plan = planContactSync(deviceRows(account), contacts, { it.contact.id }, { it.fingerprint }, keepMissing)

        val total = plan.writes
        var done = 0
        onProgress(done, total)
        fun apply(operations: ArrayList<ContentProviderOperation>, count: Int) {
            if (Thread.interrupted()) throw InterruptedException()
            if (operations.isNotEmpty()) resolver.applyBatch(ContactsContract.AUTHORITY, operations)
            done += count
            onProgress(done, total)
        }

        for (chunk in plan.deletes.chunked(DELETE_BATCH_CHUNK_SIZE)) {
            val operations = chunk.mapTo(arrayListOf()) { rawId ->
                ContentProviderOperation.newDelete(ContentUris.withAppendedId(rawUri, rawId)).build()
            }
            apply(operations, chunk.size)
        }

        // Updated in place: the old data rows go and new ones are written
        // against the same raw contact id.
        for (chunk in plan.updates.chunked(CONTACTS_BATCH_CHUNK_SIZE)) {
            val operations = arrayListOf<ContentProviderOperation>()
            for ((rawId, item) in chunk) {
                operations += ContentProviderOperation.newDelete(dataUri)
                    .withSelection("${ContactsContract.Data.RAW_CONTACT_ID} = ?", arrayOf(rawId.toString()))
                    .build()
                operations += ContentProviderOperation.newUpdate(ContentUris.withAppendedId(rawUri, rawId))
                    .withValue(ContactsContract.RawContacts.SYNC1, item.fingerprint)
                    .withValue(ContactsContract.RawContacts.DIRTY, 0)
                    .build()
                dataRows(item.contact).forEach { values ->
                    operations += ContentProviderOperation.newInsert(dataUri)
                        .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                        .withValues(values)
                        .build()
                }
            }
            apply(operations, chunk.size)
        }

        // Chunked rather than one batch for the whole account: a contact's photo
        // can be large, and a single oversized transaction risks
        // TransactionTooLargeException on the binder call to the provider.
        for (chunk in plan.inserts.chunked(CONTACTS_BATCH_CHUNK_SIZE)) {
            val operations = arrayListOf<ContentProviderOperation>()
            for (item in chunk) {
                val rawContactOpIndex = operations.size
                operations += ContentProviderOperation.newInsert(rawUri)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, account.name)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, account.type)
                    .withValue(ContactsContract.RawContacts.SOURCE_ID, item.contact.id)
                    .withValue(ContactsContract.RawContacts.SYNC1, item.fingerprint)
                    .build()
                dataRows(item.contact).forEach { values ->
                    operations += ContentProviderOperation.newInsert(dataUri)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactOpIndex)
                        .withValues(values)
                        .build()
                }
            }
            apply(operations, chunk.size)
        }
        return plan
    }

    private fun deviceRows(account: Account): List<DeviceRawContact> {
        val rows = mutableListOf<DeviceRawContact>()
        context.contentResolver.query(
            asSyncAdapter(ContactsContract.RawContacts.CONTENT_URI, account),
            arrayOf(
                ContactsContract.RawContacts._ID,
                ContactsContract.RawContacts.SOURCE_ID,
                ContactsContract.RawContacts.SYNC1,
                ContactsContract.RawContacts.DELETED,
            ),
            "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ?",
            arrayOf(account.name, account.type),
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                rows += DeviceRawContact(
                    rawId = cursor.getLong(0),
                    sourceId = cursor.getString(1),
                    fingerprint = cursor.getString(2),
                    deleted = cursor.getInt(3) != 0,
                )
            }
        }
        return rows
    }

    private fun dataRows(contact: Contact): List<ContentValues> {
        val rows = mutableListOf<ContentValues>()
        fun row(mimeType: String, values: ContentValues.() -> Unit) {
            rows += ContentValues().apply {
                put(ContactsContract.Data.MIMETYPE, mimeType)
                values()
            }
        }

        row(CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE) {
            put(CommonDataKinds.StructuredName.DISPLAY_NAME, contact.name)
            put(CommonDataKinds.StructuredName.GIVEN_NAME, contact.name.substringBeforeLast(' ', missingDelimiterValue = contact.name))
            if (contact.name.contains(' ')) {
                put(CommonDataKinds.StructuredName.FAMILY_NAME, contact.name.substringAfterLast(' '))
            }
        }
        contact.emails.filter { it.value.isNotBlank() }.forEach { email ->
            row(CommonDataKinds.Email.CONTENT_ITEM_TYPE) {
                put(CommonDataKinds.Email.ADDRESS, email.value)
                putChannelType(CommonDataKinds.Email.TYPE, CommonDataKinds.Email.LABEL, email, emailTypes)
            }
        }
        contact.phones.filter { it.value.isNotBlank() }.forEach { phone ->
            row(CommonDataKinds.Phone.CONTENT_ITEM_TYPE) {
                put(CommonDataKinds.Phone.NUMBER, phone.value)
                putChannelType(CommonDataKinds.Phone.TYPE, CommonDataKinds.Phone.LABEL, phone, phoneTypes)
            }
        }
        avatarBytes(contact.avatar)?.let { photoBytes ->
            row(CommonDataKinds.Photo.CONTENT_ITEM_TYPE) {
                put(CommonDataKinds.Photo.PHOTO, photoBytes)
            }
        }
        contact.work.firstOrNull { it.isOngoing }?.let { work ->
            row(CommonDataKinds.Organization.CONTENT_ITEM_TYPE) {
                put(CommonDataKinds.Organization.COMPANY, work.organization)
                work.title?.let { put(CommonDataKinds.Organization.TITLE, it) }
            }
        }
        contact.addresses.filter { it.lines.isNotEmpty() && it.isOngoing }.forEach { address ->
            row(CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE) {
                when (address.kind) {
                    ChannelKind.WORK -> put(CommonDataKinds.StructuredPostal.TYPE, CommonDataKinds.StructuredPostal.TYPE_WORK)
                    ChannelKind.CUSTOM -> {
                        put(CommonDataKinds.StructuredPostal.TYPE, CommonDataKinds.StructuredPostal.TYPE_CUSTOM)
                        put(CommonDataKinds.StructuredPostal.LABEL, address.label?.ifBlank { null } ?: "Other")
                    }
                    else -> put(CommonDataKinds.StructuredPostal.TYPE, CommonDataKinds.StructuredPostal.TYPE_HOME)
                }
                put(CommonDataKinds.StructuredPostal.STREET, listOfNotNull(address.street1, address.street2).joinToString("\n"))
                put(CommonDataKinds.StructuredPostal.CITY, address.locality)
                put(CommonDataKinds.StructuredPostal.REGION, address.region)
                put(CommonDataKinds.StructuredPostal.POSTCODE, address.postcode)
                put(CommonDataKinds.StructuredPostal.COUNTRY, address.country)
            }
        }
        contact.nickname?.takeIf { it.isNotBlank() }?.let { nickname ->
            row(CommonDataKinds.Nickname.CONTENT_ITEM_TYPE) {
                put(CommonDataKinds.Nickname.NAME, nickname)
                put(CommonDataKinds.Nickname.TYPE, CommonDataKinds.Nickname.TYPE_DEFAULT)
            }
        }
        contact.dates.forEach { date ->
            val eventDate = phoneEventDate(date.date) ?: return@forEach
            row(CommonDataKinds.Event.CONTENT_ITEM_TYPE) {
                put(CommonDataKinds.Event.START_DATE, eventDate)
                when (date.kind) {
                    ContactDateKind.BIRTHDAY -> put(CommonDataKinds.Event.TYPE, CommonDataKinds.Event.TYPE_BIRTHDAY)
                    ContactDateKind.ANNIVERSARY -> put(CommonDataKinds.Event.TYPE, CommonDataKinds.Event.TYPE_ANNIVERSARY)
                    ContactDateKind.CUSTOM -> {
                        put(CommonDataKinds.Event.TYPE, CommonDataKinds.Event.TYPE_CUSTOM)
                        put(CommonDataKinds.Event.LABEL, date.label?.ifBlank { null } ?: "Other")
                    }
                }
            }
        }
        contact.socials.forEach { social ->
            val url = socialUrl(social.platform, social.handle) ?: return@forEach
            row(CommonDataKinds.Website.CONTENT_ITEM_TYPE) {
                put(CommonDataKinds.Website.URL, url)
                put(CommonDataKinds.Website.TYPE, CommonDataKinds.Website.TYPE_PROFILE)
            }
        }
        contact.notes?.let { note ->
            row(CommonDataKinds.Note.CONTENT_ITEM_TYPE) {
                put(CommonDataKinds.Note.NOTE, note)
            }
        }
        return rows
    }

    private fun avatarBytes(avatar: String?): ByteArray? {
        if (avatar.isNullOrBlank()) return null
        return try {
            val value = avatar.trim()
            val comma = value.indexOf(',')
            val encoded = if (comma >= 0) value.substring(comma + 1) else value
            Base64.decode(encoded, Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        /**
         * Kept for the life of the sync service's process so consecutive syncs
         * reuse the same [VaultClient] instead of re-fetching and re-verifying
         * every object in the vault on each run. Syncs never run in parallel
         * (see `syncadapter.xml`), so these need no locking. [forgetSession]
         * drops them when contact sync is turned off or the device signs out.
         */
        @Volatile
        private var cachedSession: Session? = null

        @Volatile
        private var vaultClient: VaultClient? = null

        fun forgetSession() {
            cachedSession = null
            vaultClient = null
        }
    }
}

/**
 * Marks a provider call as coming from the sync adapter: deletes then remove
 * rows outright instead of flagging them `DELETED` for a sync to purge, and
 * writes do not set `DIRTY`.
 */
internal fun asSyncAdapter(uri: Uri, account: Account): Uri = uri.buildUpon()
    .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
    .appendQueryParameter(ContactsContract.RawContacts.ACCOUNT_NAME, account.name)
    .appendQueryParameter(ContactsContract.RawContacts.ACCOUNT_TYPE, account.type)
    .build()

/** Contacts per `applyBatch` call: large enough to cut round trips, small enough to stay under the provider's per-transaction size limit even with photos attached. */
private const val CONTACTS_BATCH_CHUNK_SIZE = 50

private const val DELETE_BATCH_CHUNK_SIZE = 200

private const val RECENT_SYNC_WINDOW_MS = 2 * 60 * 1000L

private const val TAG = "SealbookSync"

internal class ChannelTypes(val work: Int, val home: Int, val mobile: Int, val custom: Int)

internal val emailTypes = ChannelTypes(
    CommonDataKinds.Email.TYPE_WORK,
    CommonDataKinds.Email.TYPE_HOME,
    CommonDataKinds.Email.TYPE_MOBILE,
    CommonDataKinds.Email.TYPE_CUSTOM,
)

internal val phoneTypes = ChannelTypes(
    CommonDataKinds.Phone.TYPE_WORK,
    CommonDataKinds.Phone.TYPE_HOME,
    CommonDataKinds.Phone.TYPE_MOBILE,
    CommonDataKinds.Phone.TYPE_CUSTOM,
)

internal fun channelType(kind: ChannelKind, types: ChannelTypes): Int = when (kind) {
    ChannelKind.WORK -> types.work
    ChannelKind.HOME -> types.home
    ChannelKind.MOBILE -> types.mobile
    ChannelKind.CUSTOM -> types.custom
}

private fun ContentValues.putChannelType(typeColumn: String, labelColumn: String, channel: ContactChannel, types: ChannelTypes) {
    put(typeColumn, channelType(channel.kind, types))
    if (channel.kind == ChannelKind.CUSTOM) {
        put(labelColumn, channel.label?.ifBlank { null } ?: "Other")
    }
}
