package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Inter
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Faint
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

/**
 * The search box a list keeps under its header, after desktop's: a 40dp well
 * darker than the page, with a clear button once something is typed.
 */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    /** What the keyboard's search key does, in place of putting the keyboard away. */
    onSearch: (() -> Unit)? = null,
    icon: ImageVector = Icons.Default.Search,
    clearLabel: String = "Clear search",
) {
    val colors = SealbookTheme.colors
    val keyboard = LocalSoftwareKeyboardController.current
    val well = if (colors.isDark) Color.Black.copy(alpha = 0.25f) else colors.surface
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(well, Radius.Md)
            .border(1.dp, colors.divider, Radius.Md)
            .padding(start = Space.Md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.Sm),
    ) {
        Icon(icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(IconSize.Sm))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text(placeholder, color = Faint, fontSize = FontSize.Body, maxLines = 1)
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(fontFamily = Inter, color = TextPrimary, fontSize = FontSize.Body),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() ?: keyboard?.hide() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQueryChange("") }) {
                Icon(Icons.Default.Close, contentDescription = clearLabel, tint = TextMuted, modifier = Modifier.size(IconSize.Sm))
            }
        }
    }
}
