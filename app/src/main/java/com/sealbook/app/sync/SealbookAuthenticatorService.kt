package com.sealbook.app.sync

import android.app.Service
import android.content.Intent
import android.os.IBinder

class SealbookAuthenticatorService : Service() {
    private val authenticator by lazy { SealbookAuthenticator(this) }

    override fun onBind(intent: Intent?): IBinder = authenticator.iBinder
}
