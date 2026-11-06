package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.ui.theme.*

/** The web's `tonePill`: a collection name on a soft wash of its colour. */
@Composable
fun TonePill(text: String, tone: Color?, modifier: Modifier = Modifier, maxWidth: Dp = 140.dp) {
    val shape = RoundedCornerShape(50)
    Text(
        text = text,
        color = tone?.let { lerp(TextMuted, it, 0.55f) } ?: TextMuted,
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .widthIn(max = maxWidth)
            .clip(shape)
            .background(tone?.copy(alpha = 0.06f) ?: Color.Transparent)
            .border(1.dp, tone?.copy(alpha = 0.22f) ?: Line, shape)
            .padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/** The scope in view, under the header; tapping it opens the collection sheet. */
@Composable
fun ScopeBar(name: String, tone: Color?, count: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(tone ?: TextMuted))
        Spacer(modifier = Modifier.width(8.dp))
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = name,
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = "$count", color = TextMuted, fontSize = 11.sp)
        }
        Icon(Icons.Default.ExpandMore, contentDescription = "Change", tint = TextMuted, modifier = Modifier.size(18.dp))
    }
}

/** A small uppercase heading, as the web's overview sections use. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        color = TextMuted,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.6.sp,
        modifier = modifier,
    )
}
