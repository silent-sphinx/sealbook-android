package com.sealbook.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Control
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookColors
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space

/**
 * Primary is the single main action of a surface, Danger confirms something
 * destructive, Soft is a tinted action that sits beside content without
 * competing with Primary, Secondary is an outline for everything else.
 */
enum class ButtonTone { Primary, Danger, Soft, Secondary, DangerSecondary }

private class ButtonColors(val container: Color, val content: Color, val border: Color?)

private fun SealbookColors.forTone(tone: ButtonTone) = when (tone) {
    ButtonTone.Primary -> ButtonColors(accent, onAccent, null)
    ButtonTone.Danger -> ButtonColors(danger, onAccent, null)
    ButtonTone.Soft -> ButtonColors(accentSoft, accent, null)
    ButtonTone.Secondary -> ButtonColors(Color.Transparent, text, dividerStrong)
    ButtonTone.DangerSecondary -> ButtonColors(Color.Transparent, danger, dividerStrong)
}

/**
 * The app's one text button, after desktop's form button: radius 8, 13sp
 * semibold, filled or outlined by [tone].
 *
 * [busy] swaps the label for a spinner of the same size so the button does not
 * resize while a save runs, and also blocks further taps.
 */
@Composable
fun SbButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: ButtonTone = ButtonTone.Primary,
    busy: Boolean = false,
    icon: ImageVector? = null,
    compact: Boolean = false,
) {
    val theme = SealbookTheme.colors
    val colors = theme.forTone(tone)
    Button(
        onClick = { if (!busy) onClick() },
        enabled = enabled,
        modifier = modifier.heightIn(min = if (compact) Control.Regular else Control.Large),
        shape = Radius.Md,
        border = colors.border?.let { BorderStroke(1.dp, it) },
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.container,
            contentColor = colors.content,
            disabledContainerColor = if (colors.border == null) theme.surface else Color.Transparent,
            disabledContentColor = theme.faint,
        ),
        contentPadding = if (compact) {
            PaddingValues(horizontal = Space.Md, vertical = Space.Xs)
        } else {
            PaddingValues(horizontal = Space.Lg, vertical = Space.Sm)
        },
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(IconSize.Sm), color = colors.content, strokeWidth = 2.dp)
        } else {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(IconSize.Sm))
                Spacer(modifier = Modifier.width(Space.Sm))
            }
            Text(text, fontSize = if (compact) FontSize.Caption else FontSize.Small, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * A screen's create action, floating above the bottom bar: a compact accent
 * button with a glyph and a label, in place of a Material FAB.
 */
@Composable
fun PrimaryAction(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SealbookTheme.colors
    Button(
        onClick = onClick,
        modifier = modifier
            .height(44.dp)
            .shadow(elevation = 8.dp, shape = Radius.Md, ambientColor = Color.Black, spotColor = Color.Black),
        shape = Radius.Md,
        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
        contentPadding = PaddingValues(start = 14.dp, end = Space.Lg),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(IconSize.Md))
        Spacer(modifier = Modifier.width(Space.Sm))
        Text(text, fontSize = FontSize.Small, fontWeight = FontWeight.SemiBold)
    }
}
