package com.sealbook.app.reminders

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.sealbook.app.data.calendar.ReminderEntry
import org.json.JSONArray
import org.json.JSONObject

/**
 * The upcoming reminders, kept so they can fire while the vault is locked.
 *
 * Holds titles, times and locations for the next [com.sealbook.app.data.calendar.Reminders.HORIZON_DAYS]
 * days and nothing that opens the vault, sealed under the Keystore like the
 * device keys beside it.
 */
class ReminderStore(context: Context) {

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        PREFS,
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        context,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun load(): List<ReminderEntry> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { entryOf(array.getJSONObject(it)) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun save(entries: List<ReminderEntry>) {
        val array = JSONArray()
        entries.forEach { array.put(jsonOf(it)) }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private fun jsonOf(entry: ReminderEntry) = JSONObject().apply {
        put("key", entry.key)
        put("event_id", entry.eventId)
        put("fire_at", entry.fireAt)
        put("title", entry.title)
        put("all_day", entry.allDay)
        put("start_at", entry.startAt)
        entry.endAt?.let { put("end_at", it) }
        entry.location?.let { put("location", it) }
        entry.contactId?.let { put("contact_id", it) }
        entry.detail?.let { put("detail", it) }
    }

    private fun entryOf(json: JSONObject) = ReminderEntry(
        key = json.getString("key"),
        eventId = json.getString("event_id"),
        fireAt = json.getLong("fire_at"),
        title = json.getString("title"),
        allDay = json.getBoolean("all_day"),
        startAt = json.getLong("start_at"),
        endAt = if (json.has("end_at")) json.getLong("end_at") else null,
        location = if (json.has("location")) json.getString("location") else null,
        contactId = if (json.has("contact_id")) json.getString("contact_id") else null,
        detail = if (json.has("detail")) json.getString("detail") else null,
    )

    private companion object {
        const val PREFS = "sealbook_reminders"
        const val KEY = "entries"
    }
}
