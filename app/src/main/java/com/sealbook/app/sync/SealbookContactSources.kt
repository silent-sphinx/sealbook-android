package com.sealbook.app.sync

import android.Manifest
import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.storage.SignedOutDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object SealbookContactSources {
    private const val PERIODIC_SYNC_SECONDS = 6L * 60 * 60

    /** Outlives the screen a sign-out closes, which would otherwise cancel the removal. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Makes the phone's Sealbook accounts match [selectedBookIds]: one account
     * per selected book, named after it. Accounts are matched by book id, so a
     * renamed book replaces its account instead of gaining a second one.
     */
    @Synchronized
    fun enable(
        context: Context,
        session: Session,
        addressBooks: List<AddressBook>,
        selectedBookIds: Set<String> = addressBooks.map { it.id }.toSet()
    ) {
        if (!hasWriteContactsPermission(context) || SignedOutDevice.matches(session.state.deviceId)) return

        val accountManager = AccountManager.get(context)
        storeSession(context, session)

        val selectedBooks = addressBooks.filter { it.id in selectedBookIds }
        val wanted = selectedBooks.associate { it.id to accountName(session, it) }
        val kept = mutableSetOf<String>()
        val removedBookIds = mutableSetOf<String>()
        accountManager.getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE).forEach { account ->
            val bookId = accountManager.getUserData(account, SealbookSyncConstants.BOOK_ID_KEY)
            if (bookId != null && wanted[bookId] == account.name && kept.add(bookId)) return@forEach
            removeAccount(context, account)
            if (bookId != null && bookId !in wanted) removedBookIds += bookId
        }
        ContactSyncStatus.forget(context, removedBookIds)

        val added = mutableMapOf<String, Account>()
        selectedBooks.forEach { book ->
            val account = Account(wanted.getValue(book.id), SealbookSyncConstants.ACCOUNT_TYPE)
            if (book.id !in kept) {
                accountManager.addAccountExplicitly(
                    account,
                    null,
                    Bundle().apply { putString(SealbookSyncConstants.BOOK_ID_KEY, book.id) }
                )
            }
            ContentResolver.setIsSyncable(account, SealbookSyncConstants.AUTHORITY, 1)
            ContentResolver.setSyncAutomatically(account, SealbookSyncConstants.AUTHORITY, true)
            ContentResolver.addPeriodicSync(account, SealbookSyncConstants.AUTHORITY, Bundle.EMPTY, PERIODIC_SYNC_SECONDS)
            ensureAccountVisible(context, account)
            if (book.id !in kept) added[book.id] = account
        }
        requestSync(context, added)
    }

    fun isEnabled(context: Context): Boolean = accounts(context).isNotEmpty()

    fun enabledBookIds(context: Context): Set<String> = accountsByBook(context).keys

    fun accountsByBook(context: Context): Map<String, Account> {
        val accountManager = AccountManager.get(context)
        return accounts(context)
            .mapNotNull { account ->
                accountManager.getUserData(account, SealbookSyncConstants.BOOK_ID_KEY)?.let { it to account }
            }
            .toMap()
    }

    /** Drops the keys contact sync holds. Its contacts stay on the phone, and an unlock can sync them again. */
    fun forgetSession(context: Context) {
        try {
            // First, as a sync that ends after this sees it and drops its own copy.
            SyncSessionStorage(context).clear()
        } finally {
            SealbookSyncAdapter.forgetSession()
        }
    }

    fun disable(context: Context) {
        // The keys go first, so that nothing below can fail and leave them behind.
        forgetSession(context)
        synchronized(this) {
            accounts(context).forEach { removeAccount(context, it) }
            ContactSyncStatus.clear(context)
        }
    }

    /**
     * Forgets contact sync for a device that has signed out. Runs behind the
     * caller, as removing many contacts takes seconds.
     */
    fun signOut(context: Context) {
        scope.launch {
            try {
                disable(context)
            } catch (error: Exception) {
                Log.e("SealbookSync", "contact sync could not be fully removed at sign-out", error)
            }
        }
    }

    fun syncNow(context: Context, session: Session, bookIds: Set<String>? = null) {
        storeSession(context, session)
        requestSync(context, accountsByBook(context).filterKeys { bookIds == null || it in bookIds })
    }

    fun cancel(context: Context) {
        accounts(context).forEach { ContentResolver.cancelSync(it, SealbookSyncConstants.AUTHORITY) }
        ContactSyncStatus.settleQueued(context)
    }

    fun isPending(account: Account): Boolean =
        runCatching { ContentResolver.isSyncPending(account, SealbookSyncConstants.AUTHORITY) }.getOrDefault(false)

    fun isActive(account: Account): Boolean =
        runCatching { ContentResolver.isSyncActive(account, SealbookSyncConstants.AUTHORITY) }.getOrDefault(false)

    fun isAutoSyncOn(): Boolean = runCatching { ContentResolver.getMasterSyncAutomatically() }.getOrDefault(true)

    fun deviceContactCount(context: Context, account: Account): Int? {
        if (!hasReadContactsPermission(context)) return null
        return context.contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(ContactsContract.RawContacts._ID),
            "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND " +
                "${ContactsContract.RawContacts.ACCOUNT_TYPE} = ? AND " +
                "${ContactsContract.RawContacts.DELETED} = 0",
            arrayOf(account.name, account.type),
            null
        )?.use { it.count }
    }

    fun hasWriteContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun hasReadContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    fun ensureAccountVisible(context: Context, account: Account) {
        if (!hasWriteContactsPermission(context)) return

        val resolver = context.contentResolver
        val selection = "${ContactsContract.Settings.ACCOUNT_NAME} = ? AND " +
            "${ContactsContract.Settings.ACCOUNT_TYPE} = ?"
        val values = android.content.ContentValues().apply {
            put(ContactsContract.Settings.ACCOUNT_NAME, account.name)
            put(ContactsContract.Settings.ACCOUNT_TYPE, account.type)
            put(ContactsContract.Settings.UNGROUPED_VISIBLE, 1)
        }
        if (resolver.update(ContactsContract.Settings.CONTENT_URI, values, selection, arrayOf(account.name, account.type)) == 0) {
            resolver.insert(ContactsContract.Settings.CONTENT_URI, values)
        }
    }

    /** Replaces the phone sync's saved session, if it keeps one, after the key changed under it. */
    fun refreshSession(context: Context, session: Session) {
        if (!session.offline) SyncSessionStorage(context).replace(session)
    }

    /** An offline session has no token or collection key, so it must not replace a working one. */
    private fun storeSession(context: Context, session: Session) {
        if (!session.offline) SyncSessionStorage(context).save(session)
    }

    private fun accounts(context: Context): Array<Account> =
        AccountManager.get(context).getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE)

    private fun removeAccount(context: Context, account: Account) {
        ContentResolver.cancelSync(account, SealbookSyncConstants.AUTHORITY)
        ContentResolver.setSyncAutomatically(account, SealbookSyncConstants.AUTHORITY, false)
        if (hasWriteContactsPermission(context)) {
            context.contentResolver.delete(
                asSyncAdapter(ContactsContract.RawContacts.CONTENT_URI, account),
                "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND " +
                    "${ContactsContract.RawContacts.ACCOUNT_TYPE} = ?",
                arrayOf(account.name, account.type)
            )
        }
        AccountManager.get(context).removeAccountExplicitly(account)
    }

    /** One job for all of [accounts]: the adapter syncs every queued book in a single run. */
    private fun requestSync(context: Context, accounts: Map<String, Account>) {
        val account = accounts.values.firstOrNull() ?: return
        ContactSyncStatus.queued(context, accounts.keys)
        ContentResolver.requestSync(
            account,
            SealbookSyncConstants.AUTHORITY,
            Bundle().apply {
                putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
                putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
            }
        )
    }

    private fun accountName(session: Session, book: AddressBook): String =
        "${session.state.username} - ${book.name}"
}
