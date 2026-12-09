package com.sealbook.app.data.storage

import android.content.Context
import android.content.SharedPreferences
import com.sealbook.app.data.model.FeatureKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The sections the bottom bar shows between Home and More. */
object PinnedTabs {
    const val MAX = 3

    /**
     * The bar's sections: the saved picks that are still switched on, in section order.
     * With nothing saved, the first [MAX] that are on. A pick whose feature was turned
     * off is skipped and nothing takes its place, so the bar never changes behind the
     * person's back beyond losing what they can no longer open.
     */
    fun resolve(saved: List<FeatureKey>?, enabled: List<FeatureKey>): List<FeatureKey> {
        val on = FeatureKey.entries.filter { it in enabled }
        if (saved == null) return on.take(MAX)
        return on.filter { it in saved }.take(MAX)
    }

    fun encode(keys: List<FeatureKey>): String = keys.joinToString(",") { it.key }

    fun decode(raw: String?): List<FeatureKey>? =
        raw?.split(",")?.mapNotNull { FeatureKey.from(it.trim()) }
}

/** The device's pinned sections. Plain preferences: which tabs show says nothing about the vault. */
object PinnedTabsStore {
    private const val PREFS = "sealbook_tabs"
    private const val KEY = "pinned"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _saved = MutableStateFlow<List<FeatureKey>?>(null)
    val saved: StateFlow<List<FeatureKey>?> = _saved.asStateFlow()

    fun init(context: Context) {
        val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        _saved.value = PinnedTabs.decode(store.getString(KEY, null))
    }

    fun save(keys: List<FeatureKey>) {
        prefs?.edit()?.putString(KEY, PinnedTabs.encode(keys))?.apply()
        _saved.value = keys
    }
}
