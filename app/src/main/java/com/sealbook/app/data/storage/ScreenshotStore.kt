package com.sealbook.app.data.storage

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether this device may take screenshots of the vault. Off until the user allows it. */
object ScreenshotStore {
    private const val PREFS = "sealbook_screenshots"
    private const val KEY = "allowed"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _allowed = MutableStateFlow(false)
    val allowed: StateFlow<Boolean> = _allowed.asStateFlow()

    fun init(context: Context) {
        val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        _allowed.value = store.getBoolean(KEY, false)
    }

    fun save(allowed: Boolean) {
        prefs?.edit()?.putBoolean(KEY, allowed)?.apply()
        _allowed.value = allowed
    }
}
