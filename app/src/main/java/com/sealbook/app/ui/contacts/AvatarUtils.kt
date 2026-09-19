package com.sealbook.app.ui.contacts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.Line
import java.io.ByteArrayOutputStream

fun uriToOptimizedBase64(context: Context, uri: Uri): String? {
    return try {
        val inputStream = context.contentResolver.openInputStream(uri) ?: return null
        val original = BitmapFactory.decodeStream(inputStream) ?: return null
        val maxDim = 400
        val width = original.width
        val height = original.height
        val scale = if (width > maxDim || height > maxDim) {
            maxDim.toFloat() / maxOf(width, height)
        } else {
            1.0f
        }
        val scaled = if (scale < 1.0f) {
            Bitmap.createScaledBitmap(original, (width * scale).toInt(), (height * scale).toInt(), true)
        } else original

        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        val bytes = baos.toByteArray()
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        "data:image/jpeg;base64,$b64"
    } catch (_: Exception) {
        null
    }
}

@Composable
fun rememberAvatarBitmap(avatarString: String?): ImageBitmap? {
    return remember(avatarString) {
        if (avatarString.isNullOrBlank()) null
        else {
            try {
                val clean = avatarString.trim()
                val commaIdx = clean.indexOf(',')
                val b64 = if (commaIdx != -1) clean.substring(commaIdx + 1) else clean
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
}

@Composable
fun ContactAvatar(
    name: String,
    avatar: String?,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
    showCameraBadge: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val imageBitmap = rememberAvatarBitmap(avatar)

    val (bgHsl, textHsl) = remember(name) {
        var hash = 0
        for (c in name) {
            hash = c.code + ((hash shl 5) - hash)
        }
        val hue = (kotlin.math.abs(hash) % 360).toFloat()
        val bgArgb = ColorUtils.HSLToColor(floatArrayOf(hue, 0.30f, 0.25f))
        val textArgb = ColorUtils.HSLToColor(floatArrayOf(hue, 0.40f, 0.75f))
        Pair(Color(bgArgb), Color(textArgb))
    }

    val initials = remember(name) {
        val parts = name.trim().split(Regex("\\s+"))
        if (parts.size >= 2) {
            "${parts.first().take(1)}${parts.last().take(1)}".uppercase()
        } else {
            name.take(1).uppercase().ifBlank { "?" }
        }
    }

    val fontSize = (size.value * 0.38f).sp

    Box(
        modifier = modifier
            .size(size)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "Profile Picture",
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .border(1.dp, Line, CircleShape),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(bgHsl)
                    .border(1.dp, Line.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    color = textHsl,
                    fontSize = fontSize,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (showCameraBadge) {
            Box(
                modifier = Modifier
                    .size((size.value * 0.35f).dp)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(Accent)
                    .border(1.5.dp, Background, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.PhotoCamera,
                    contentDescription = "Change photo",
                    tint = Background,
                    modifier = Modifier.size((size.value * 0.22f).dp)
                )
            }
        }
    }
}
