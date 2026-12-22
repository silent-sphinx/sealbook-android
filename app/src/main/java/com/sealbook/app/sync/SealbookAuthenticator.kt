package com.sealbook.app.sync

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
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

    /**
     * Always refused. Contact sync reads its session from this app's own sealed
     * storage, so only another app would ask, and a token reads the vault's
     * ciphertext and metadata.
     */
    override fun getAuthToken(
        response: AccountAuthenticatorResponse,
        account: Account,
        authTokenType: String,
        options: Bundle?
    ): Bundle = Bundle().apply {
        putInt(AccountManager.KEY_ERROR_CODE, AccountManager.ERROR_CODE_UNSUPPORTED_OPERATION)
        putString(AccountManager.KEY_ERROR_MESSAGE, "Sealbook does not share its session")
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
        const val HAS_FEATURES = "booleanResult"
    }
}
