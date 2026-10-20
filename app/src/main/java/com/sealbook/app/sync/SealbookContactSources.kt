package com.sealbook.app.sync

import android.Manifest
import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Session

object SealbookContactSources {
    fun enable(
        context: Context,
        session: Session,
        addressBooks: List<AddressBook>,
        selectedBookIds: Set<String> = addressBooks.map { it.id }.toSet()
    ) {
        if (!hasWriteContactsPermission(context)) return

        val accountManager = AccountManager.get(context)
        SyncSessionStorage(context).save(session)

        val selectedBooks = addressBooks.filter { it.id in selectedBookIds }
        accountManager.getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE)
            .filter { account ->
                accountManager.getUserData(account, SealbookSyncConstants.BOOK_ID_KEY) !in selectedBookIds
            }
            .forEach { account ->
                ContentResolver.cancelSync(account, SealbookSyncConstants.AUTHORITY)
                ContentResolver.setSyncAutomatically(account, SealbookSyncConstants.AUTHORITY, false)
                removeAccountContacts(context, account)
                accountManager.removeAccountExplicitly(account)
            }

        selectedBooks.forEach { book ->
            val account = Account(accountName(session, book), SealbookSyncConstants.ACCOUNT_TYPE)
            if (accountManager.getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE).none { it.name == account.name }) {
                accountManager.addAccountExplicitly(
                    account,
                    null,
                    Bundle().apply {
                        putString(SealbookSyncConstants.BOOK_ID_KEY, book.id)
                    }
                )
            }
            ContentResolver.setIsSyncable(account, SealbookSyncConstants.AUTHORITY, 1)
            ContentResolver.setSyncAutomatically(account, SealbookSyncConstants.AUTHORITY, true)
            ensureAccountVisible(context, account)
            ContentResolver.requestSync(
                account,
                SealbookSyncConstants.AUTHORITY,
                Bundle().apply {
                    putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
                    putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
                }
            )
        }
    }

    fun isEnabled(context: Context): Boolean =
        AccountManager.get(context).getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE).isNotEmpty()

    fun enabledBookIds(context: Context): Set<String> =
        AccountManager.get(context)
            .getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE)
            .mapNotNull { account ->
                AccountManager.get(context).getUserData(account, SealbookSyncConstants.BOOK_ID_KEY)
            }
            .toSet()

    fun disable(context: Context) {
        val accountManager = AccountManager.get(context)
        accountManager.getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE).forEach { account ->
            ContentResolver.cancelSync(account, SealbookSyncConstants.AUTHORITY)
            ContentResolver.setSyncAutomatically(account, SealbookSyncConstants.AUTHORITY, false)
            removeAccountContacts(context, account)
            accountManager.removeAccountExplicitly(account)
        }
        SyncSessionStorage(context).clear()
    }

    private fun removeAccountContacts(context: Context, account: Account) {
        if (!hasWriteContactsPermission(context)) return

        context.contentResolver.delete(
            android.provider.ContactsContract.RawContacts.CONTENT_URI,
            "${android.provider.ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND " +
                "${android.provider.ContactsContract.RawContacts.ACCOUNT_TYPE} = ?",
            arrayOf(account.name, account.type)
        )
    }

    fun hasWriteContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_CONTACTS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun ensureAccountVisible(context: Context, account: Account) {
        if (!hasWriteContactsPermission(context)) return

        val resolver = context.contentResolver
        val selection = "${android.provider.ContactsContract.Settings.ACCOUNT_NAME} = ? AND " +
            "${android.provider.ContactsContract.Settings.ACCOUNT_TYPE} = ?"
        val values = android.content.ContentValues().apply {
            put(android.provider.ContactsContract.Settings.ACCOUNT_NAME, account.name)
            put(android.provider.ContactsContract.Settings.ACCOUNT_TYPE, account.type)
            put(android.provider.ContactsContract.Settings.UNGROUPED_VISIBLE, 1)
        }
        if (resolver.update(
                android.provider.ContactsContract.Settings.CONTENT_URI,
                values,
                selection,
                arrayOf(account.name, account.type)
            ) == 0
        ) {
            resolver.insert(android.provider.ContactsContract.Settings.CONTENT_URI, values)
        }
    }
    
    fun syncNow(context: Context, session: Session) {
        SyncSessionStorage(context).save(session)
        val accounts = AccountManager.get(context)
            .getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE)
        accounts.forEach { account ->
            ContentResolver.requestSync(
                account,
                SealbookSyncConstants.AUTHORITY,
                Bundle().apply {
                    putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
                    putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
                }
            )
        }
    }

    private fun accountName(session: Session, book: AddressBook): String =
        "${session.state.username} - ${book.name}"
}
