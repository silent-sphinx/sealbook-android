package com.sealbook.app.data.storage

import android.content.Context
import android.content.SharedPreferences
import java.time.DayOfWeek
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The day calendar weeks open on. [day] is null when the phone's locale decides. */
enum class WeekStart(val key: String, val label: String, val day: DayOfWeek?) {
    PHONE("phone", "Phone default", null),
    SUNDAY("sunday", "Sunday", DayOfWeek.SUNDAY),
    MONDAY("monday", "Monday", DayOfWeek.MONDAY);

    companion object {
        fun from(key: String?): WeekStart = entries.firstOrNull { it.key == key } ?: PHONE
    }
}

/** Calendar choices that belong to this device. */
object CalendarPrefsStore {
    private const val PREFS = "sealbook_calendar"
    private const val WEEK_START = "week_start"
    private const val EVENT_REMINDERS = "event_reminders"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _weekStart = MutableStateFlow(WeekStart.PHONE)
    val weekStart: StateFlow<WeekStart> = _weekStart.asStateFlow()

    private val _eventReminders = MutableStateFlow(true)

    /** Whether reminders set on events raise notifications here. */
    val eventReminders: StateFlow<Boolean> = _eventReminders.asStateFlow()

    fun init(context: Context) {
        val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        _weekStart.value = WeekStart.from(store.getString(WEEK_START, null))
        _eventReminders.value = store.getBoolean(EVENT_REMINDERS, true)
    }

    fun saveWeekStart(choice: WeekStart) {
        prefs?.edit()?.putString(WEEK_START, choice.key)?.apply()
        _weekStart.value = choice
    }

    fun saveEventReminders(on: Boolean) {
        prefs?.edit()?.putBoolean(EVENT_REMINDERS, on)?.apply()
        _eventReminders.value = on
    }
}
