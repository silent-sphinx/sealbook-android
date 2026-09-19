package com.sealbook.app.sync

import android.app.Service
import android.content.Intent
import android.os.IBinder

class SealbookSyncService : Service() {
    private val adapter by lazy { SealbookSyncAdapter(this, true) }

    override fun onBind(intent: Intent?): IBinder = adapter.syncAdapterBinder
}
