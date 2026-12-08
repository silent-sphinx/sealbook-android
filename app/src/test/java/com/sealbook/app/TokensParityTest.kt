package com.sealbook.app

import androidx.compose.ui.graphics.toArgb
import com.sealbook.app.data.model.AccentKey
import com.sealbook.app.data.model.DEFAULT_ACCENT
import com.sealbook.app.ui.theme.SealbookColors
import com.sealbook.app.ui.theme.darkColors
import com.sealbook.app.ui.theme.lightColors
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TokensParityTest {
    private val tokens = JSONObject(SharedFixtures.read("design/tokens.json"))

    private fun argb(hex: String): Int = (0xFF000000L or hex.removePrefix("#").toLong(16)).toInt()

    private fun fixtureNames(colors: SealbookColors): Map<String, Int> = mapOf(
        "bg" to colors.background,
        "panel" to colors.panel,
        "surface" to colors.surface,
        "elevated" to colors.elevated,
        "line" to colors.line,
        "line_light" to colors.lineLight,
        "text" to colors.text,
        "mute" to colors.mute,
        "danger" to colors.danger,
        "on_accent" to colors.onAccent,
    ).mapValues { it.value.toArgb() }

    private fun assertMatches(table: String, colors: SealbookColors) {
        val fixture = tokens.getJSONObject(table)
        val ours = fixtureNames(colors)
        for (name in fixture.keys()) {
            assertEquals("$table.$name", argb(fixture.getString(name)), ours.getValue(name))
        }
        // Everything but on_accent is pinned in both tables; the dark one derives it from bg.
        assertEquals(table, ours.keys - "on_accent", fixture.keys().asSequence().toSet() - "on_accent")
    }

    @Test
    fun dark_colors_match_the_fixture() {
        assertMatches("colors", darkColors(DEFAULT_ACCENT))
        assertEquals(darkColors(DEFAULT_ACCENT).background, darkColors(DEFAULT_ACCENT).onAccent)
    }

    @Test
    fun light_colors_match_the_fixture() {
        assertMatches("colors_light", lightColors(DEFAULT_ACCENT))
    }

    @Test
    fun accents_match_the_fixture() {
        for ((table, dark) in listOf("accents" to true, "accents_light" to false)) {
            val accents = tokens.getJSONObject(table)
            assertEquals(table, accents.keys().asSequence().toSet(), AccentKey.entries.map { it.key }.toSet())
            for (accent in AccentKey.entries) {
                val pair = accents.getJSONObject(accent.key)
                val colors = if (dark) darkColors(accent) else lightColors(accent)
                assertEquals("$table.${accent.key}", argb(pair.getString("base")), colors.accent.toArgb())
                assertEquals("$table.${accent.key}", argb(pair.getString("dim")), colors.accentDim.toArgb())
            }
        }
        assertEquals(tokens.getString("default_accent"), DEFAULT_ACCENT.key)
    }
}
