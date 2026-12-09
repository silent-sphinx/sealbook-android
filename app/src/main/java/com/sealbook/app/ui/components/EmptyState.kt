package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.DividerStrong
import com.sealbook.app.ui.theme.Surface
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

/** What a tab shows with nothing in it: one icon, a title, an optional line and one way out. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String? = null,
    loading: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
            return@Column
        }
        Column(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(Surface)
                .border(1.dp, DividerStrong, CircleShape),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(28.dp))
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(title, color = TextPrimary, fontSize = FontSize.Title, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(body, color = TextMuted, fontSize = FontSize.Caption, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(modifier = Modifier.height(20.dp))
            action()
        }
    }
}

/** The one primary action an [EmptyState] offers. */
@Composable
fun EmptyStateButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    SbButton(text = label, onClick = onClick, icon = icon)
}
