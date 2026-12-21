package com.sealbook.app

import android.app.Application
import com.sealbook.app.data.api.AttachmentSweep
import com.sealbook.app.data.TrashSweep
import com.sealbook.app.data.api.SealbookHttp
import com.sealbook.app.data.storage.PinnedTabsStore
import com.sealbook.app.data.storage.ThemeModeStore
import com.sealbook.app.data.storage.ViewSelectionStore
import com.sealbook.app.reminders.ReminderScheduler

class SealbookApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            System.loadLibrary("sealbook_android")
        } catch (_: UnsatisfiedLinkError) {
            // UniFFI can load the native library through its fallback loader.
        }
        // Builds the HTTP client once, here rather than lazily, because this is
        // the only place with a Context to read the debug build's development
        // certificate from.
        SealbookHttp.init(this)
        ReminderScheduler.init(this)
        ViewSelectionStore.init(this)
        ThemeModeStore.init(this)
        PinnedTabsStore.init(this)
        AttachmentSweep.init(this)
        com.sealbook.app.data.drive.DriveTransfers.init(this)
        // A copy opened last run may outlive it if the process was killed.
        com.sealbook.app.data.drive.DriveTransfers.wipeOpened(this)
        TrashSweep.init(this)
    }
}
