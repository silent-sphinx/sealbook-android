package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.SealbookTheme

/**
 * Desktop's round tick box: a 20dp ring that fills with the accent once ticked,
 * inside a 44dp touch target. [ring] tints the empty ring, such as by priority.
 */
@Composable
fun RoundCheck(
    checked: Boolean,
    label: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ring: Color = SealbookTheme.colors.dividerStrong,
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val circle = Modifier.size(20.dp).clip(CircleShape)
        if (checked) {
            Box(modifier = circle.background(Accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, contentDescription = null, tint = SealbookTheme.colors.onAccent, modifier = Modifier.size(14.dp))
            }
        } else {
            Box(modifier = circle.border(1.5.dp, if (enabled) ring else ring.copy(alpha = 0.4f), CircleShape))
        }
    }
}
