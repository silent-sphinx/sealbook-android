package com.sealbook.app

import com.sealbook.app.data.storage.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {
    @Test
    fun keysMatchTheDesktopPreference() {
        assertEquals(listOf("system", "light", "dark"), ThemeMode.entries.map { it.key })
        for (mode in ThemeMode.entries) assertEquals(mode, ThemeMode.from(mode.key))
    }

    @Test
    fun anUnknownKeyIsTheDefault() {
        assertEquals(ThemeMode.DEFAULT, ThemeMode.from("auto"))
        assertEquals(ThemeMode.DEFAULT, ThemeMode.from(null))
    }

    @Test
    fun systemFollowsTheDevice() {
        assertTrue(ThemeMode.SYSTEM.resolve(systemDark = true))
        assertFalse(ThemeMode.SYSTEM.resolve(systemDark = false))
        assertFalse(ThemeMode.LIGHT.resolve(systemDark = true))
        assertTrue(ThemeMode.DARK.resolve(systemDark = false))
    }
}
