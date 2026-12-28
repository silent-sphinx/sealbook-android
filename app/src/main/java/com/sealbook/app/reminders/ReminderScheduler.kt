package com.sealbook.app.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sealbook.app.MainActivity
import com.sealbook.app.R
import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.DateReminders
import com.sealbook.app.data.calendar.ReminderEntry
import com.sealbook.app.data.calendar.Reminders
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.model.resolveAddressBookId
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.storage.CalendarPrefsStore
import com.sealbook.app.data.storage.DateReminderStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import uniffi.sealbook_core.CoreContact
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.contactParse
import com.sealbook.app.data.payload.kindOf

/**
 * Turns the vault's reminders into notifications.
 *
 * The schedule is rebuilt from the decrypted vault whenever it changes and kept
 * in [ReminderStore], so reminders keep firing after the vault locks or the app
 * is killed. One alarm is armed at a time, for the soonest entry; when it fires,
 * everything due is posted and the next one is armed.
 */
object ReminderScheduler {

    private const val TAG = "ReminderScheduler"
    private const val CHANNEL = "event_reminders"
    private const val DATE_CHANNEL = "date_reminders"

    /** A reminder that comes due longer ago than this, say across a reboot, is dropped unshown. */
    private const val STALE_MS = 60 * 60 * 1000L

    @Volatile
    private var appContext: Context? = null

    /** Counts sign-outs, so a schedule being built from the vault during one is dropped. */
    @Volatile
    private var cleared = 0

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Rebuilds the schedule from the vault's objects. Called off the main thread. */
    fun refresh(objects: List<VaultObject>) {
        val context = appContext ?: return
        val startedAt = cleared
        val dateSettings = DateReminderStore(context).load()
        val eventsOn = CalendarPrefsStore.eventReminders.value
        val events = mutableListOf<CalendarEvent>()
        val calendars = mutableListOf<Calendar>()
        val cards = mutableListOf<CoreContact>()
        val awayBooks = mutableSetOf<String>()
        for (obj in objects) {
            when (kindOf(obj.contentType, obj.payload)) {
                CorePayloadKind.CALENDAR_EVENT -> if (eventsOn) events.add(CalendarSerialization.parseEvent(obj.id, obj.payload))
                CorePayloadKind.CALENDAR -> calendars.add(CalendarSerialization.parseCalendar(obj.id, obj.payload))
                CorePayloadKind.CONTACT -> if (dateSettings.enabled) cards.add(contactParse(obj.id, obj.payload))
                CorePayloadKind.ADDRESS_BOOK -> if (dateSettings.enabled) {
                    ContactSerialization.parseAddressBook(obj.id, obj.payload)
                        .takeIf { it.archived || it.hideFromAll }
                        ?.let { awayBooks.add(it.id) }
                }
                else -> Unit
            }
        }
        val now = Instant.now()
        val zone = CalendarTime.deviceZone()
        // A card in an archived or hidden address book stays quiet, as it is left
        // out of the Overview's dates.
        val live = cards.filter { resolveAddressBookId(it.addressBookId) !in awayBooks }
        val planned = (Reminders.plan(events, calendars, now, zone) + DateReminders.plan(live, dateSettings, now, zone))
            .sortedWith(compareBy({ it.fireAt }, { it.key }))
            .take(Reminders.MAX_ENTRIES)
        synchronized(this) {
            if (startedAt != cleared) return
            try {
                val store = ReminderStore(context)
                val stored = store.load()
                val entries = undelivered(stored, now.toEpochMilli(), eventsOn) + planned
                if (stored != entries) store.save(entries)
                arm(context, entries)
            } catch (error: Throwable) {
                Log.w(TAG, "could not schedule reminders", error)
            }
        }
    }

    /**
     * Stored entries that are due but not yet delivered, whose alarm may be about to
     * fire. An event's is dropped once event reminders are off.
     */
    internal fun undelivered(stored: List<ReminderEntry>, now: Long, eventsOn: Boolean): List<ReminderEntry> =
        stored.filter { it.fireAt <= now && now - it.fireAt <= STALE_MS && (eventsOn || it.contactId != null) }

    /** Posts whatever is due and arms the next alarm. */
    fun deliverDue(context: Context) {
        synchronized(this) {
            val store = ReminderStore(context)
            val now = System.currentTimeMillis()
            val (due, later) = store.load().partition { it.fireAt <= now }
            due.filter { now - it.fireAt <= STALE_MS }.forEach { post(context, it) }
            if (due.isNotEmpty()) store.save(later)
            arm(context, later)
        }
    }

    /** Forgets every reminder and takes down those showing, for a device that is signing out. */
    fun clear(context: Context) {
        synchronized(this) {
            cleared++
            ReminderStore(context).clear()
            alarmManager(context).cancel(alarmIntent(context))
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.activeNotifications
                .filter { it.notification.channelId == CHANNEL || it.notification.channelId == DATE_CHANNEL }
                .forEach { manager.cancel(it.tag, it.id) }
        }
    }

    private fun arm(context: Context, entries: List<ReminderEntry>) {
        val alarms = alarmManager(context)
        val intent = alarmIntent(context)
        val next = entries.minOfOrNull { it.fireAt }
        if (next == null) {
            alarms.cancel(intent)
            return
        }
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
        }
    }

    private fun alarmManager(context: Context): AlarmManager =
        context.getSystemService(AlarmManager::class.java)

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FIRE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun post(context: Context, entry: ReminderEntry) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val date = entry.contactId != null
        ensureChannel(context, date)
        val open = PendingIntent.getActivity(
            context,
            entry.key.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val channel = if (date) DATE_CHANNEL else CHANNEL
        // The lock screen shows that something is due, not what it is.
        val public = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setContentTitle(if (date) "Date reminder" else "Event reminder")
            .setContentText("Unlock to see the details")
            .build()
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setContentTitle(entry.title)
            .setContentText(entry.detail ?: describe(context, entry))
            .setCategory(if (date) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_EVENT)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setWhen(entry.startAt)
            .setShowWhen(false)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(entry.key, 0, notification)
        } catch (error: SecurityException) {
            Log.w(TAG, "notification refused", error)
        }
    }

    internal fun describe(context: Context, entry: ReminderEntry): String {
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(entry.startAt).atZone(zone)
        val day = dayLabel(start.toLocalDate(), LocalDate.now(zone))
        val time = DateFormat.getTimeFormat(context)
        val span = if (entry.allDay) {
            "$day, all day"
        } else {
            val end = entry.endAt?.let { " – ${time.format(Date(it))}" }.orEmpty()
            "$day, ${time.format(Date(entry.startAt))}$end"
        }
        return listOfNotNull(span, entry.location?.takeIf { it.isNotBlank() }).joinToString(" · ")
    }

    private fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> day.format(DateTimeFormatter.ofPattern("EEE d MMM"))
    }

    private fun ensureChannel(context: Context, date: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val id = if (date) DATE_CHANNEL else CHANNEL
        if (manager.getNotificationChannel(id) != null) return
        val (name, about) = if (date) {
            "Birthdays and dates" to "Reminders for dates on contacts"
        } else {
            "Event reminders" to "Reminders set on calendar events"
        }
        manager.createNotificationChannel(
            NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
                description = about
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            },
        )
    }
}
