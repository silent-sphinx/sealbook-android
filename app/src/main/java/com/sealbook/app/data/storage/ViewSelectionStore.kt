package com.sealbook.app.data.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.sealbook.app.data.model.Session

/**
 * Which address books and calendars this device has switched on, kept per
 * collection across launches. Sealed under the Keystore, since container ids
 * are vault content. A no-op until [init] runs, so unit tests need no Context.
 */
object ViewSelectionStore {
    private const val PREFS = "sealbook_view_selection"
    private const val TAG = "ViewSelectionStore"

    const val BOOKMARK_SORT = "bookmark_sort"
    const val DRIVE_SORT = "drive_sort"
    const val DRIVE_GRID = "drive_grid"
    const val CONTACT_BOOKS = "contact_books"
    const val HIDDEN_CALENDARS = "hidden_calendars"
    const val SHOWN_ARCHIVED_CALENDARS = "shown_archived_calendars"

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = try {
            EncryptedSharedPreferences.create(
                PREFS,
                MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                context.applicationContext,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (error: Throwable) {
            Log.w(TAG, "view selection will not be remembered", error)
            null
        }
    }

    fun load(session: Session, name: String): Set<String> =
        prefs?.getStringSet(keyOf(session, name), null)?.toSet() ?: emptySet()

    fun save(session: Session, name: String, ids: Set<String>) {
        val store = prefs ?: return
        val key = keyOf(session, name)
        if (ids.isEmpty()) store.edit().remove(key).apply() else store.edit().putStringSet(key, ids).apply()
    }

    fun loadChoice(session: Session, name: String): String? =
        prefs?.getString(keyOf(session, name), null)

    fun saveChoice(session: Session, name: String, value: String) {
        prefs?.edit()?.putString(keyOf(session, name), value)?.apply()
    }

    fun clear() {
        prefs?.edit()?.clear()?.apply()
    }

    private fun keyOf(session: Session, name: String) = "${session.state.collectionId}/$name"
}
