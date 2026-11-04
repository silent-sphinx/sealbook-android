package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.ui.theme.*

data class Swatch(val name: String, val hex: String) {
    val color: Color get() = Color(0xFF000000 or hex.removePrefix("#").toLong(16))
}

private class Hue(val name: String, val light: String, val base: String, val deep: String)

/** Mirrors sealbook-web's `collectionPalette.ts`; the middle row holds core's fallback tones. */
private val HUES = listOf(
    Hue("red", "#f7a8b8", "#f7768e", "#c95a6e"),
    Hue("orange", "#ffc199", "#ff9e64", "#d27b45"),
    Hue("amber", "#f2d29b", "#e0af68", "#b4884b"),
    Hue("green", "#c3e88d", "#9ece6a", "#78a44e"),
    Hue("teal", "#a8eadb", "#73daca", "#4fae9f"),
    Hue("cyan", "#b4e5ff", "#7dcfff", "#58a3d4"),
    Hue("blue", "#b4c8fb", "#7aa2f7", "#5a7fcf"),
    Hue("indigo", "#c8c7fb", "#9d9cf7", "#7473cf"),
    Hue("purple", "#d7c4fb", "#bb9af7", "#9377cf"),
    Hue("pink", "#f5b8e6", "#f08fcf", "#c06aa6"),
    Hue("slate", "#c0caf5", "#a9b1d6", "#787c99"),
)

val COLLECTION_PALETTE: List<List<Swatch>> = listOf(
    HUES.map { Swatch("Light ${it.name}", it.light) },
    HUES.map { Swatch(it.name.replaceFirstChar(Char::uppercase), it.base) },
    HUES.map { Swatch("Deep ${it.name}", it.deep) },
)

/** The first base tone none of [used] has, so a new collection stands apart. */
fun nextPaletteColor(used: Collection<String>, fallback: String): String {
    val taken = used.map { it.lowercase() }.toSet()
    return COLLECTION_PALETTE[1].firstOrNull { it.hex !in taken }?.hex ?: fallback
}

/** [color] as the 0xAARRGGBB colour of a `#rrggbb` string, or null if it is not one. */
fun hexColor(color: String?): Color? =
    color?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

/**
 * Picks a colour from [COLLECTION_PALETTE].
 *
 * [current] is the tone shown now, ticked if it is a swatch. [onReset] adds an
 * "Automatic" button that clears a stored colour back to the derived one.
 */
@Composable
fun ColourPaletteDialog(
    title: String,
    current: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    onReset: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text(title, color = TextPrimary, fontSize = 16.sp) },
        text = { PaletteGrid(selected = current, onPick = onPick) },
        confirmButton = {
            if (onReset != null) TextButton(onClick = onReset) { Text("Automatic", color = Accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

/** The swatches of [COLLECTION_PALETTE] in rows, with [selected] ticked. */
@Composable
fun PaletteGrid(selected: String?, onPick: (String) -> Unit) {
    val current = selected?.lowercase()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        COLLECTION_PALETTE.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { swatch ->
                    val picked = swatch.hex == current
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(CircleShape)
                            .background(swatch.color)
                            .border(if (picked) 2.dp else 0.dp, TextPrimary, CircleShape)
                            .clickable { onPick(swatch.hex) }
                            .semantics {
                                contentDescription = swatch.name
                                this.selected = picked
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (picked) {
                            Icon(Icons.Default.Check, null, tint = Background, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}
