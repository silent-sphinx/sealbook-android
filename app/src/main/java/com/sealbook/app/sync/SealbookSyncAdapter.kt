package com.sealbook.app.sync

import android.accounts.Account
import android.util.Log
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.Context
import android.content.SyncResult
import android.util.Base64
import android.provider.ContactsContract
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.ADDRESS_BOOK_CONTENT_TYPE
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_ID
import com.sealbook.app.data.model.isCalendarPayload
import kotlinx.coroutines.runBlocking
import org.json.JSONArray

class SealbookSyncAdapter(context: Context, autoInitialize: Boolean) :
    android.content.AbstractThreadedSyncAdapter(context, autoInitialize, false) {

    override fun onPerformSync(
        account: Account,
        extras: android.os.Bundle,
        authority: String,
        provider: android.content.ContentProviderClient,
        syncResult: SyncResult
    ) {
        if (!SealbookContactSources.hasWriteContactsPermission(context)) {
            Log.w(TAG, "Contact sync skipped: WRITE_CONTACTS permission is unavailable")
            return
        }

        val sessions = SyncSessionStorage(context)
        val stored = sessions.load() ?: run {
            vaultClients.remove(account.name)
            cachedSessions.remove(account.name)
            Log.e(TAG, "Sync skipped: no encrypted Sealbook session is available")
            syncResult.stats.numAuthExceptions++
            return
        }
        val session = sessionFor(account, stored, sessions)
        val bookId = AccountManager.getUserData(context, account, SealbookSyncConstants.BOOK_ID_KEY)
            ?: DEFAULT_ADDRESS_BOOK_ID

        try {
            SealbookContactSources.ensureAccountVisible(context, account)
            val contacts = runBlocking { fetchContacts(session, bookId, account.name) }
            replaceAccountContacts(account, contacts)
        } catch (error: Throwable) {
            Log.e(TAG, "Sealbook contact sync failed for ${account.name}", error)
            syncResult.stats.numIoExceptions++
        }
    }

    /**
     * Reuses the previous sync's session and vault client for this account while
     * the stored credentials match, so [VaultClient.readAll] walks only the change
     * feed since last time rather than the whole vault again. A sync verifies
     * rosters and manifests like any other read, so the pins it moves still have
     * to be written back through `persistState`: a background sync that forgot
     * them would leave the next one able to accept a roster this device had
     * already passed.
     */
    private fun sessionFor(
        account: Account,
        stored: com.sealbook.app.data.model.Session,
        sessions: SyncSessionStorage
    ): com.sealbook.app.data.model.Session {
        val cached = cachedSessions[account.name]
        if (cached != null &&
            cached.token == stored.token &&
            cached.collectionKey == stored.collectionKey &&
            cached.keyEpoch == stored.keyEpoch
        ) {
            return cached
        }
        stored.persistState = { sessions.save(stored) }
        cachedSessions[account.name] = stored
        vaultClients.remove(account.name)
        return stored
    }

    private fun vaultClientFor(accountKey: String, session: com.sealbook.app.data.model.Session): VaultClient =
        vaultClients.getOrPut(accountKey) { VaultClient(SealbookApi(), session) }

    private suspend fun fetchContacts(
        session: com.sealbook.app.data.model.Session,
        bookId: String,
        accountKey: String
    ): List<Contact> {
        // Through readAll, the same manifest-verified read every screen and the
        // account export use: it walks the change feed, verifies it against the
        // signed manifest, and opens cache-miss rows in parallel instead of one at
        // a time, so a sync no longer re-decrypts the whole vault serially. Reusing
        // the vault client across syncs (see sessionFor) is what lets that change
        // feed walk start from where the last sync left off instead of from zero.
        val export = vaultClientFor(accountKey, session).readAll()
        val contacts = mutableListOf<Contact>()
        for (objectValue in export.objects) {
            try {
                val id = objectValue.id
                val plain = objectValue.payload
                val effectiveContentType = objectValue.contentType
                if (effectiveContentType != com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE) continue
                val payloadType = org.json.JSONObject(plain).optString("@type", "")
                if (effectiveContentType == ADDRESS_BOOK_CONTENT_TYPE || payloadType == "AddressBook") continue
                if (isCalendarPayload(effectiveContentType, plain)) continue
                if (payloadType != "Card") continue
                val contact = ContactSerialization.parseCard(
                    id,
                    plain,
                    objectValue.ciphertext,
                    objectValue.paddedSize
                )
                // An archived contact is out of its book here too, so it does
                // not linger in the phone's address book after being put away.
                if (contact.addressBookId == bookId &&
                    !contact.archived &&
                    contact.name != com.sealbook.app.data.model.UNNAMED_CONTACT_NAME
                ) {
                    contacts.add(contact)
                }
            } catch (_: Throwable) {
                // Ignore malformed records during a read-only sync.
            }
        }
        return contacts
    }

    private fun replaceAccountContacts(account: Account, contacts: List<Contact>) {
        val resolver = context.contentResolver
        val rawUri = ContactsContract.RawContacts.CONTENT_URI
        val selection = "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ?"
        resolver.delete(rawUri, selection, arrayOf(account.name, account.type))

        // Chunked rather than one batch for the whole account: a contact's photo
        // can be large, and a single oversized transaction risks
        // TransactionTooLargeException on the binder call to the provider.
        for (chunk in contacts.chunked(CONTACTS_BATCH_CHUNK_SIZE)) {
            val operations = arrayListOf<ContentProviderOperation>()
            for (contact in chunk) {
                // The raw contact and its data rows go in the same batch, with the
                // data rows pointing back at the raw contact by operation index
                // rather than by id: a per-contact insert()+applyBatch() pair would
                // cost two provider round trips per contact instead of one per chunk.
                val rawContactOpIndex = operations.size
                operations += ContentProviderOperation.newInsert(rawUri)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, account.name)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, account.type)
                    .withValue(ContactsContract.RawContacts.SOURCE_ID, contact.id)
                    .withValue(ContactsContract.RawContacts.DIRTY, 0)
                    .withValue(ContactsContract.RawContacts.DELETED, 0)
                    .build()

                operations += dataOperation(rawContactOpIndex, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE) {
                    put(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, contact.name)
                    put(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, contact.name.substringBeforeLast(' ', missingDelimiterValue = contact.name))
                    if (contact.name.contains(' ')) {
                        put(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, contact.name.substringAfterLast(' '))
                    }
                }
                contact.emails.forEach { email ->
                    operations += dataOperation(rawContactOpIndex, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE) {
                        put(ContactsContract.CommonDataKinds.Email.ADDRESS, email.value)
                        put(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_OTHER)
                    }
                }
                avatarBytes(contact.avatar)?.let { photoBytes ->
                    operations += dataOperation(rawContactOpIndex, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE) {
                        put(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                    }
                }
                contact.phones.forEach { phone ->
                    operations += dataOperation(rawContactOpIndex, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE) {
                        put(ContactsContract.CommonDataKinds.Phone.NUMBER, phone.value)
                        put(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_OTHER)
                    }
                }
                contact.work.firstOrNull()?.let { work ->
                    operations += dataOperation(rawContactOpIndex, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE) {
                        put(ContactsContract.CommonDataKinds.Organization.COMPANY, work.organization)
                        work.title?.let { put(ContactsContract.CommonDataKinds.Organization.TITLE, it) }
                    }
                }
                contact.address?.let { address ->
                    operations += dataOperation(rawContactOpIndex, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE) {
                        put(ContactsContract.CommonDataKinds.StructuredPostal.STREET, listOfNotNull(address.street1, address.street2).joinToString("\n"))
                        put(ContactsContract.CommonDataKinds.StructuredPostal.CITY, address.locality)
                        put(ContactsContract.CommonDataKinds.StructuredPostal.REGION, address.region)
                        put(ContactsContract.CommonDataKinds.StructuredPostal.POSTCODE, address.postcode)
                        put(ContactsContract.CommonDataKinds.StructuredPostal.COUNTRY, address.country)
                    }
                }
                contact.notes?.let { note ->
                    operations += dataOperation(rawContactOpIndex, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE) {
                        put(ContactsContract.CommonDataKinds.Note.NOTE, note)
                    }
                }
            }
            if (operations.isNotEmpty()) resolver.applyBatch(ContactsContract.AUTHORITY, operations)
        }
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

    private fun dataOperation(
        rawContactOpIndex: Int,
        mimeType: String,
        values: android.content.ContentValues.() -> Unit
    ): ContentProviderOperation = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactOpIndex)
        .withValue(ContactsContract.Data.MIMETYPE, mimeType)
        .apply { android.content.ContentValues().apply(values).valueSet().forEach { entry -> withValue(entry.key, entry.value) } }
        .build()

    companion object {
        /**
         * Kept for the life of the sync service's process, keyed by account name,
         * so consecutive syncs reuse the same [VaultClient] (and the session whose
         * credentials it was built from) instead of re-fetching and re-verifying
         * every object in the vault on each run.
         */
        private val cachedSessions = java.util.concurrent.ConcurrentHashMap<String, com.sealbook.app.data.model.Session>()
        private val vaultClients = java.util.concurrent.ConcurrentHashMap<String, VaultClient>()
    }
}

/** Contacts per `applyBatch` call: large enough to cut round trips, small enough to stay under the provider's per-transaction size limit even with photos attached. */
private const val CONTACTS_BATCH_CHUNK_SIZE = 50

private const val TAG = "SealbookSync"

private object AccountManager {
    fun getUserData(context: Context, account: Account, key: String): String? =
        android.accounts.AccountManager.get(context).getUserData(account, key)
}
