package com.sealbook.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Control
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Line
import com.sealbook.app.ui.theme.OnAccent
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.Surface
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

enum class ButtonTone { Primary, Danger, Secondary, DangerSecondary }

/**
 * The app's one filled or outlined button.
 *
 * Primary is the single main action of a surface, Danger confirms something
 * destructive, Secondary is for an action that should not compete with either.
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
    val outlined = tone == ButtonTone.Secondary || tone == ButtonTone.DangerSecondary
    val content: @Composable () -> Unit = {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(IconSize.Sm),
                color = if (outlined) Accent else OnAccent,
                strokeWidth = 2.dp,
            )
        } else {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(IconSize.Sm))
                Spacer(modifier = Modifier.width(Space.Sm))
            }
            Text(text, fontSize = if (compact) FontSize.Caption else FontSize.Body, fontWeight = FontWeight.SemiBold)
        }
    }
    val sized = modifier.heightIn(min = if (compact) Control.Regular else Control.Large)
    val padding = if (compact) {
        PaddingValues(horizontal = Space.Md, vertical = Space.Xs)
    } else {
        PaddingValues(horizontal = Space.Lg, vertical = Space.Sm)
    }
    if (outlined) {
        OutlinedButton(
            onClick = { if (!busy) onClick() },
            enabled = enabled,
            modifier = sized,
            shape = Radius.Md,
            border = BorderStroke(1.dp, Line),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Surface,
                contentColor = if (tone == ButtonTone.DangerSecondary) Danger else TextPrimary,
                disabledContentColor = TextMuted,
            ),
            contentPadding = padding,
            content = { content() },
        )
    } else {
        Button(
            onClick = { if (!busy) onClick() },
            enabled = enabled,
            modifier = sized,
            shape = Radius.Md,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (tone == ButtonTone.Danger) Danger else Accent,
                contentColor = OnAccent,
                disabledContainerColor = Surface,
                disabledContentColor = TextMuted,
            ),
            contentPadding = padding,
            content = { content() },
        )
    }
}
