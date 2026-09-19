package com.sealbook.app.sync

import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Session

object SealbookContactSources {
    fun enable(context: Context, session: Session, addressBooks: List<AddressBook>) {
        val accountManager = AccountManager.get(context)
        SyncSessionStorage(context).save(session)

        addressBooks.forEach { book ->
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
            ContentResolver.requestSync(
                account,
                SealbookSyncConstants.AUTHORITY,
                Bundle().apply { putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true) }
            )
        }
    }

    fun disable(context: Context) {
        val accountManager = AccountManager.get(context)
        accountManager.getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE).forEach { account ->
            ContentResolver.setSyncAutomatically(account, SealbookSyncConstants.AUTHORITY, false)
            accountManager.removeAccountExplicitly(account)
        }
        SyncSessionStorage(context).clear()
    }
    
    fun syncNow(context: Context, session: Session) {
        SyncSessionStorage(context).save(session)
        val accounts = AccountManager.get(context)
            .getAccountsByType(SealbookSyncConstants.ACCOUNT_TYPE)
        accounts.forEach { account ->
            ContentResolver.requestSync(
                account,
                SealbookSyncConstants.AUTHORITY,
                Bundle().apply { putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true) }
            )
        }
    }

    private fun accountName(session: Session, book: AddressBook): String =
        "${session.state.username} - ${book.name}"
}
