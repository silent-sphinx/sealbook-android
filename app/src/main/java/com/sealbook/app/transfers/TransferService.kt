package com.sealbook.app.transfers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sealbook.app.MainActivity
import com.sealbook.app.R
import com.sealbook.app.data.drive.DriveTransfers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the process running while files are moving. It does none of the work:
 * [DriveTransfers] does, and this follows its list and stops when nothing is left.
 */
class TransferService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sealbook:transfers")
            .apply { setReferenceCounted(false) }
        scope.launch {
            DriveTransfers.all.map(TransferNotice::of).distinctUntilChanged().conflate().collect { notice ->
                if (notice == null) {
                    stopSelf()
                    return@collect
                }
                if (notice.moving) wakeLock.acquire(WAKE_MS) else wakeLock.release()
                show(this@TransferService, NOTICE_ID, notification(notice))
                delay(UPDATE_MS)
            }
        }
        scope.launch {
            // One long chunk changes nothing in the list, so the lock is renewed by the clock as well.
            while (true) {
                delay(WAKE_MS / 2)
                if (TransferNotice.of(DriveTransfers.all.value)?.moving == true) wakeLock.acquire(WAKE_MS)
            }
        }
    }

    // Not restarted after the process ends, as the session went with it.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) DriveTransfers.pause()
        // Android ends the app if a start is not answered with this, so it is even when everything has just finished.
        val notice = TransferNotice.of(DriveTransfers.all.value)
        ServiceCompat.startForeground(this, NOTICE_ID, notification(notice), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (notice == null) stopSelf()
        return START_NOT_STICKY
    }

    /** Android has given this app all the background time it gets today, and ends it if this is not obeyed at once. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        // Before the pause, which locks an app that was closed, and the notice of that replaces this one.
        show(
            this, LIMIT_ID,
            base(this).setContentTitle("Transfers are paused")
                .setContentText("Android limits how long they can run in the background. Open Sealbook to continue.")
                .setAutoCancel(true)
                .build(),
        )
        DriveTransfers.pause(untilOpened = true)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock.release()
        super.onDestroy()
    }

    private fun notification(notice: TransferNotice?) = base(this)
        .setContentTitle(notice?.title ?: "Finishing transfers")
        .setContentText(if (notice?.moving == false) "Waiting for the server" else notice?.percent?.let { "$it%" })
        .setProgress(100, notice?.percent ?: 0, notice?.percent == null)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .addAction(
            0, "Pause",
            PendingIntent.getService(
                this, 0, Intent(this, TransferService::class.java).setAction(ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    companion object {
        private const val CHANNEL = "transfers"
        private const val NOTICE_ID = 1
        private const val LIMIT_ID = 2
        private const val LOCKED_ID = 3
        private const val ACTION_PAUSE = "com.sealbook.app.PAUSE_TRANSFERS"
        private const val UPDATE_MS = 1_000L
        private const val WAKE_MS = 10 * 60_000L

        private fun base(context: Context): NotificationCompat.Builder {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "File transfers", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Uploads and downloads that are under way"
                },
            )
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_transfer)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(
                    PendingIntent.getActivity(context, 0, MainActivity.openingDrive(context), PendingIntent.FLAG_IMMUTABLE),
                )
        }

        private fun show(context: Context, id: Int, notification: android.app.Notification) {
            try {
                NotificationManagerCompat.from(context).notify(id, notification)
            } catch (error: SecurityException) {
                // Not allowed to notify. The transfers go on without it.
                Log.w("SealbookTransfers", "notification refused", error)
            }
        }

        /** Runs the service whenever something is transferring, and says so when a lock has stopped uploads. */
        fun follow(context: Context, scope: CoroutineScope) {
            scope.launch {
                DriveTransfers.all.map { TransferNotice.of(it) != null }.distinctUntilChanged().collect { if (it) start(context) }
            }
            scope.launch {
                // Null leaves a notice from an earlier run of the app, whose uploads still wait.
                DriveTransfers.awaitingUnlock.filterNotNull().collect { showLocked(context, it) }
            }
        }

        private fun showLocked(context: Context, uploads: Int) {
            NotificationManagerCompat.from(context).cancel(LIMIT_ID)
            if (uploads == 0) {
                NotificationManagerCompat.from(context).cancel(LOCKED_ID)
                return
            }
            show(
                context, LOCKED_ID,
                base(context).setContentTitle(TransferNotice.locked(uploads))
                    .setContentText("Unlock Sealbook to continue.")
                    .build(),
            )
        }

        /** Android only allows this while the app is on screen, or just after. */
        private fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java))
            } catch (error: IllegalStateException) {
                Log.w("SealbookTransfers", "transfers will stop if the app is closed", error)
            }
        }

        /** The app is on screen again, which also gives it back its time in the background. */
        fun onAppShown(context: Context) {
            NotificationManagerCompat.from(context).cancel(LIMIT_ID)
            DriveTransfers.onAppShown()
            if (TransferNotice.of(DriveTransfers.all.value) != null) start(context)
        }
    }
}
