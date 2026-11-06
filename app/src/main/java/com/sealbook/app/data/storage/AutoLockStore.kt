package com.sealbook.app.data.storage

import android.content.Context

/** How long this device may sit idle before the vault locks. Kept per device, as on the web. */
class AutoLockStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): Int = prefs.getInt(KEY, DEFAULT_MINUTES).takeIf { it in OPTIONS } ?: DEFAULT_MINUTES

    fun save(minutes: Int) {
        prefs.edit().putInt(KEY, minutes).apply()
    }

    companion object {
        private const val PREFS = "sealbook_auto_lock"
        private const val KEY = "minutes"

        /** Minutes of inactivity before the vault locks; 0 never locks. */
        val OPTIONS = listOf(1, 5, 15, 30, 60, 240, 0)
        const val DEFAULT_MINUTES = 15

        fun label(minutes: Int): String = when {
            minutes == 0 -> "Never"
            minutes == 1 -> "After 1 minute"
            minutes < 60 -> "After $minutes minutes"
            minutes == 60 -> "After 1 hour"
            else -> "After ${minutes / 60} hours"
        }
    }
}
