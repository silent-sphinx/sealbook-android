package com.sealbook.app.data.storage

import android.content.Context

/** What the reminders for dates on contact cards are set to. */
data class DateReminderSettings(
    val enabled: Boolean = false,
    /** Days before the date its reminder comes. */
    val leadDays: Int = 0,
    /** Minutes past midnight, in the device's zone. */
    val minutes: Int = DateReminderStore.DEFAULT_MINUTES,
)

/**
 * Whether birthdays and other dates on cards raise reminders, kept per device.
 * Off until asked for: nobody has agreed to be told about their contacts.
 */
class DateReminderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load() = DateReminderSettings(
        enabled = prefs.getBoolean(ENABLED, false),
        leadDays = prefs.getInt(LEAD, 0).takeIf { it in LEADS } ?: 0,
        minutes = prefs.getInt(MINUTES, DEFAULT_MINUTES).takeIf { it in 0 until MINUTES_PER_DAY } ?: DEFAULT_MINUTES,
    )

    fun save(settings: DateReminderSettings) {
        prefs.edit()
            .putBoolean(ENABLED, settings.enabled)
            .putInt(LEAD, settings.leadDays)
            .putInt(MINUTES, settings.minutes)
            .apply()
    }

    companion object {
        private const val PREFS = "sealbook_date_reminders"
        private const val ENABLED = "enabled"
        private const val LEAD = "lead_days"
        private const val MINUTES = "minutes"

        const val DEFAULT_MINUTES = 9 * 60
        private const val MINUTES_PER_DAY = 24 * 60

        /** The leads offered, in days before the date. */
        val LEADS = listOf(0, 1, 7)

        /** The times of day offered, in minutes past midnight. */
        val TIMES = listOf(8 * 60, 9 * 60, 12 * 60, 18 * 60)

        fun leadLabel(days: Int): String = when (days) {
            0 -> "On the day"
            1 -> "1 day before"
            else -> "$days days before"
        }

        fun timeLabel(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)
    }
}
