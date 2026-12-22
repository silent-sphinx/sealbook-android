package com.sealbook.app.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock

/**
 * The recovery words on the clipboard: hidden from its preview, and taken back
 * off after [KEEP_MS] or at a lock.
 */
object SecretClipboard {
    /** Long enough to paste into a password manager, as on desktop. */
    const val KEEP_MS = 60_000L
    private const val LABEL = "Recovery words"

    @Volatile
    private var held = false

    fun copy(context: Context, text: String) {
        val clip = ClipData.newPlainText(LABEL, text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard(context).setPrimaryClip(clip)
        held = true
        clearLater(context)
    }

    /** For a lock, which has no business clearing anything but the words. */
    fun clearIfHeld(context: Context) {
        if (held) clear(context)
    }

    /** Leaves the clipboard alone if something else can be seen to have been copied since. */
    fun clear(context: Context) {
        held = false
        alarms(context).cancel(alarmIntent(context))
        val clipboard = clipboard(context)
        // Null while another app is in front, when the words may well still be there.
        val description = clipboard.primaryClipDescription
        if (description != null && description.label != LABEL) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            clipboard.clearPrimaryClip()
        } else {
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }

    /**
     * An alarm, because pasting the words means leaving the app, and the system
     * may then freeze it or end it before a timer of its own runs.
     */
    private fun clearLater(context: Context) {
        val alarms = alarms(context)
        val at = SystemClock.elapsedRealtime() + KEEP_MS
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarmIntent(context))
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarmIntent(context))
        }
    }

    private fun clipboard(context: Context) = context.getSystemService(ClipboardManager::class.java)

    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, SecretClipboardReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

class SecretClipboardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = SecretClipboard.clear(context)
}
