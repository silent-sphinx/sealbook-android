package com.sealbook.app

import android.app.Application
import com.sealbook.app.data.api.AttachmentSweep
import com.sealbook.app.data.Sessions
import com.sealbook.app.data.TrashSweep
import com.sealbook.app.data.api.SealbookHttp
import com.sealbook.app.data.storage.CalendarPrefsStore
import com.sealbook.app.data.storage.PinnedTabsStore
import com.sealbook.app.data.storage.ScreenshotStore
import com.sealbook.app.data.storage.ThemeModeStore
import com.sealbook.app.data.storage.ViewSelectionStore
import com.sealbook.app.reminders.ReminderScheduler
import com.sealbook.app.transfers.TransferService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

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
        ScreenshotStore.init(this)
        CalendarPrefsStore.init(this)
        AttachmentSweep.init(this)
        com.sealbook.app.data.drive.DriveTransfers.init(this)
        Sessions.init(this)
        TransferService.follow(this, CoroutineScope(SupervisorJob() + Dispatchers.Main))
        // A copy opened last run may outlive it if the process was killed.
        com.sealbook.app.data.drive.DriveTransfers.wipeOpened(this)
        TrashSweep.init(this)
    }
}
