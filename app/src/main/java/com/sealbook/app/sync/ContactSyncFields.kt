package com.sealbook.app.sync

import android.content.Context
import android.content.SharedPreferences
import com.sealbook.app.data.model.Contact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A kind of detail the phone's Contacts app can carry. The name is always written. */
enum class ContactSyncField(val label: String, val hint: String?) {
    PHONES("Phone numbers", null),
    EMAILS("Email addresses", null),
    PHOTO("Photo", null),
    WORK("Job and company", "Current role only"),
    ADDRESSES("Addresses", "Current addresses only"),
    NICKNAME("Nickname", null),
    DATES("Birthdays and dates", "Only dates with a day, month and year"),
    WEBSITES("Social profiles", "Shown as website links"),
    NOTES("Notes", "Notes may hold private details"),
}

val DEFAULT_SYNC_FIELDS: Set<ContactSyncField> = ContactSyncField.entries.toSet()

fun encodeSyncFields(fields: Set<ContactSyncField>): String =
    fields.map { it.name }.sorted().joinToString(",")

/** Unknown names are ignored so a field removed in a later build does not break the setting. */
fun decodeSyncFields(value: String?): Set<ContactSyncField> {
    if (value == null) return DEFAULT_SYNC_FIELDS
    val byName = ContactSyncField.entries.associateBy { it.name }
    return value.split(',').mapNotNull { byName[it] }.toSet()
}

/** The contact as it should reach the phone: everything the user switched off is blanked. */
fun Contact.forPhone(fields: Set<ContactSyncField>): Contact = copy(
    phones = if (ContactSyncField.PHONES in fields) phones else emptyList(),
    emails = if (ContactSyncField.EMAILS in fields) emails else emptyList(),
    avatar = if (ContactSyncField.PHOTO in fields) avatar else null,
    work = if (ContactSyncField.WORK in fields) work else emptyList(),
    addresses = if (ContactSyncField.ADDRESSES in fields) addresses else emptyList(),
    nickname = if (ContactSyncField.NICKNAME in fields) nickname else null,
    dates = if (ContactSyncField.DATES in fields) dates else emptyList(),
    socials = if (ContactSyncField.WEBSITES in fields) socials else emptyList(),
    notes = if (ContactSyncField.NOTES in fields) notes else null,
)

/** Android's Event rows need a full date, so year-only and month-only dates are left off the phone. */
fun phoneEventDate(date: String): String? =
    date.trim().takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) }

object ContactSyncFields {
    private const val PREFS = "sealbook_contacts_sync_fields"
    private const val KEY = "fields"

    private val _fields = MutableStateFlow(DEFAULT_SYNC_FIELDS)
    val fields: StateFlow<Set<ContactSyncField>> = _fields.asStateFlow()

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        _fields.value = load(context)
    }

    /** Read straight from disk: the sync adapter can run in a process that never called [init]. */
    fun load(context: Context): Set<ContactSyncField> =
        decodeSyncFields(preferences(context).getString(KEY, null))

    fun set(context: Context, fields: Set<ContactSyncField>) {
        preferences(context).edit().putString(KEY, encodeSyncFields(fields)).apply()
        _fields.value = fields
    }

    private fun preferences(context: Context): SharedPreferences =
        prefs ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
}
