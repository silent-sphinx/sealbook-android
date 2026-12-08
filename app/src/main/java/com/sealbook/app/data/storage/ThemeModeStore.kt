package com.sealbook.app.data.storage

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Light or dark is a device preference, as on desktop; the accent is an account setting. */
enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    fun resolve(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        /** Dark until every screen has been checked in light; then System, as on desktop. */
        val DEFAULT = DARK

        fun from(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * The device's theme mode. Plain preferences: the choice says nothing about the vault.
 * Holds [ThemeMode.DEFAULT] until [init] runs, so unit tests need no Context.
 */
object ThemeModeStore {
    private const val PREFS = "sealbook_theme"
    private const val KEY = "mode"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _mode = MutableStateFlow(ThemeMode.DEFAULT)
    val mode: StateFlow<ThemeMode> = _mode.asStateFlow()

    fun init(context: Context) {
        val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        _mode.value = ThemeMode.from(store.getString(KEY, null))
    }

    fun save(mode: ThemeMode) {
        prefs?.edit()?.putString(KEY, mode.key)?.apply()
        _mode.value = mode
    }
}
