package com.sealbook.app.sync

import android.accounts.Account
import android.util.Log
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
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
import uniffi.sealbook_android.decryptContact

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
        val session = sessions.load() ?: run {
            Log.e(TAG, "Sync skipped: no encrypted Sealbook session is available")
            syncResult.stats.numAuthExceptions++
            return
        }
        // A sync verifies rosters and manifests like any other read, so the pins it
        // moves have to be written back: a background sync that forgot them would
        // leave the next one able to accept a roster this device had already passed.
        session.persistState = { sessions.save(session) }
        val bookId = AccountManager.getUserData(context, account, SealbookSyncConstants.BOOK_ID_KEY)
            ?: DEFAULT_ADDRESS_BOOK_ID

        try {
            SealbookContactSources.ensureAccountVisible(context, account)
            val contacts = runBlocking { fetchContacts(session, bookId) }
            replaceAccountContacts(account, contacts)
        } catch (error: Throwable) {
            Log.e(TAG, "Sealbook contact sync failed for ${account.name}", error)
            syncResult.stats.numIoExceptions++
        }
    }

    private suspend fun fetchContacts(session: com.sealbook.app.data.model.Session, bookId: String): List<Contact> {
        // Through the vault client, so the sync walks every page of the change feed
        // and checks what it was served against the collection's signed manifest. A
        // single unpaginated read would have quietly stopped at the first page, and
        // rebuilt the phone's address book from part of the vault.
        val rows = VaultClient(SealbookApi(), session).listSealed()
        val contacts = mutableListOf<Contact>()
        for (objectValue in rows) {
            if (objectValue.tombstone) continue
            val contentType = objectValue.contentType
            if (contentType == ADDRESS_BOOK_CONTENT_TYPE) continue
            try {
                val id = objectValue.id
                val decrypted = decryptContact(
                    session.collectionKey,
                    id,
                    session.state.collectionId,
                    objectValue.nonce,
                    objectValue.ciphertext,
                    objectValue.paddedSize
                )
                val envelope = runCatching { org.json.JSONObject(decrypted) }.getOrNull()
                val isEnvelope = envelope?.optInt("version", 0) == 1 &&
                    envelope.has("payload") && envelope.has("contentType")
                if (isEnvelope && envelope.optBoolean("tombstone", false)) continue
                val plain = if (isEnvelope) envelope?.optString("payload", "") ?: "" else decrypted
                val effectiveContentType = if (isEnvelope) {
                    envelope?.optString("contentType", contentType) ?: contentType
                } else {
                    contentType
                }
                if (effectiveContentType != com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE) continue
                val payloadType = org.json.JSONObject(plain).optString("@type", "")
                if (effectiveContentType == ADDRESS_BOOK_CONTENT_TYPE || payloadType == "AddressBook") continue
                if (isCalendarPayload(effectiveContentType, plain)) continue
                if (payloadType != "Card") continue
                val contact = ContactSerialization.parseCard(
                    id,
                    plain,
                    objectValue.ciphertext,
                    objectValue.paddedSize.toLong()
                )
                if (contact.addressBookId == bookId && contact.name != com.sealbook.app.data.model.UNNAMED_CONTACT_NAME) {
                    contacts.add(contact)
                }
            } catch (_: Throwable) {
                // Ignore malformed or undecryptable records during a read-only sync.
            }
        }
        return contacts
    }

    private fun replaceAccountContacts(account: Account, contacts: List<Contact>) {
        val resolver = context.contentResolver
        val rawUri = ContactsContract.RawContacts.CONTENT_URI
        val selection = "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ?"
        resolver.delete(rawUri, selection, arrayOf(account.name, account.type))

        for (contact in contacts) {
            val rawContactId = ContentUris.parseId(
                resolver.insert(
                    rawUri,
                    android.content.ContentValues().apply {
                        put(ContactsContract.RawContacts.ACCOUNT_NAME, account.name)
                        put(ContactsContract.RawContacts.ACCOUNT_TYPE, account.type)
                        put(ContactsContract.RawContacts.SOURCE_ID, contact.id)
                        put(ContactsContract.RawContacts.DIRTY, 0)
                        put(ContactsContract.RawContacts.DELETED, 0)
                    }
                ) ?: continue
            )

            val operations = arrayListOf<ContentProviderOperation>()
            operations += dataOperation(rawContactId, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE) {
                put(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, contact.name)
                put(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, contact.name.substringBeforeLast(' ', missingDelimiterValue = contact.name))
                if (contact.name.contains(' ')) {
                    put(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, contact.name.substringAfterLast(' '))
                }
            }
            contact.emails.forEach { email ->
                operations += dataOperation(rawContactId, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE) {
                    put(ContactsContract.CommonDataKinds.Email.ADDRESS, email.value)
                    put(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_OTHER)
                }
            }
            avatarBytes(contact.avatar)?.let { photoBytes ->
                operations += dataOperation(rawContactId, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE) {
                    put(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                }
            }
            contact.phones.forEach { phone ->
                operations += dataOperation(rawContactId, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE) {
                    put(ContactsContract.CommonDataKinds.Phone.NUMBER, phone.value)
                    put(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_OTHER)
                }
            }
            contact.work.firstOrNull()?.let { work ->
                operations += dataOperation(rawContactId, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE) {
                    put(ContactsContract.CommonDataKinds.Organization.COMPANY, work.organization)
                    work.title?.let { put(ContactsContract.CommonDataKinds.Organization.TITLE, it) }
                }
            }
            contact.address?.let { address ->
                operations += dataOperation(rawContactId, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE) {
                    put(ContactsContract.CommonDataKinds.StructuredPostal.STREET, listOfNotNull(address.street1, address.street2).joinToString("\n"))
                    put(ContactsContract.CommonDataKinds.StructuredPostal.CITY, address.locality)
                    put(ContactsContract.CommonDataKinds.StructuredPostal.REGION, address.region)
                    put(ContactsContract.CommonDataKinds.StructuredPostal.POSTCODE, address.postcode)
                    put(ContactsContract.CommonDataKinds.StructuredPostal.COUNTRY, address.country)
                }
            }
            contact.notes?.let { note ->
                operations += dataOperation(rawContactId, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE) {
                    put(ContactsContract.CommonDataKinds.Note.NOTE, note)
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
        rawContactId: Long,
        mimeType: String,
        values: android.content.ContentValues.() -> Unit
    ): ContentProviderOperation = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
        .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
        .withValue(ContactsContract.Data.MIMETYPE, mimeType)
        .apply { android.content.ContentValues().apply(values).valueSet().forEach { entry -> withValue(entry.key, entry.value) } }
        .build()
}

private const val TAG = "SealbookSync"

private object AccountManager {
    fun getUserData(context: Context, account: Account, key: String): String? =
        android.accounts.AccountManager.get(context).getUserData(account, key)
}
