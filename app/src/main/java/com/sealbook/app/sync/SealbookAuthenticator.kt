package com.sealbook.app.sync

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.NetworkErrorException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.sealbook.app.MainActivity

class SealbookAuthenticator(context: Context) : AbstractAccountAuthenticator(context) {
    private val appContext = context.applicationContext
    override fun editProperties(response: AccountAuthenticatorResponse, accountType: String): Bundle = Bundle()

    override fun addAccount(
        response: AccountAuthenticatorResponse,
        accountType: String,
        authTokenType: String?,
        requiredFeatures: Array<out String>?,
        options: Bundle?
    ): Bundle = Bundle().apply {
        putParcelable(
            AccountManagerKeys.INTENT,
            Intent(appContext, MainActivity::class.java).apply {
                putExtra("open_settings", true)
            }
        )
    }

    override fun confirmCredentials(
        response: AccountAuthenticatorResponse,
        account: Account,
        options: Bundle?
    ): Bundle = Bundle()

    override fun getAuthToken(
        response: AccountAuthenticatorResponse,
        account: Account,
        authTokenType: String,
        options: Bundle?
    ): Bundle {
        val session = SyncSessionStorage(appContext).load()
        return if (session != null && account.type == SealbookSyncConstants.ACCOUNT_TYPE) {
            Bundle().apply {
                putString(AccountManagerKeys.ACCOUNT_NAME, account.name)
                putString(AccountManagerKeys.ACCOUNT_TYPE, account.type)
                putString(AccountManagerKeys.AUTHTOKEN, session.token)
                putString(AccountManagerKeys.AUTHTOKEN_TYPE, authTokenType)
            }
        } else {
            Bundle().apply {
                putParcelable(AccountManagerKeys.INTENT, Intent(appContext, MainActivity::class.java))
            }
        }
    }

    override fun getAuthTokenLabel(authTokenType: String): String = "Sealbook session"

    override fun updateCredentials(
        response: AccountAuthenticatorResponse,
        account: Account,
        authTokenType: String?,
        options: Bundle?
    ): Bundle = Bundle()

    override fun hasFeatures(
        response: AccountAuthenticatorResponse,
        account: Account,
        features: Array<out String>
    ): Bundle = Bundle().apply { putBoolean(AccountManagerKeys.HAS_FEATURES, false) }

    private object AccountManagerKeys {
        const val INTENT = "intent"
        const val ACCOUNT_NAME = "authAccount"
        const val ACCOUNT_TYPE = "accountType"
        const val AUTHTOKEN = "authtoken"
        const val AUTHTOKEN_TYPE = "authtokenType"
        const val HAS_FEATURES = "booleanResult"
    }
}
