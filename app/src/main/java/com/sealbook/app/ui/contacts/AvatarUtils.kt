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
import com.sealbook.app.data.DecryptedCache
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.DividerStrong
import com.sealbook.app.ui.theme.SealbookTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

/**
 * Decoded avatars, keyed by the (trimmed) source string. An entry's bitmap is
 * null once a string is known not to decode, so a broken avatar is not retried
 * on every scroll. Bounded by decoded byte cost, since a 400px avatar is ~640KB
 * of ARGB and a long list would otherwise pin them all.
 */
private object AvatarBitmapCache {
    private class Entry(val bitmap: ImageBitmap?)

    private val maxBytes = (Runtime.getRuntime().maxMemory() / 16L)
        .coerceIn(4L * 1024 * 1024, Int.MAX_VALUE.toLong())
        .toInt()

    private val cache = DecryptedCache<Entry>(maxBytes) { entry ->
        entry.bitmap?.let { (it.width * it.height * 4).coerceAtLeast(1) } ?: 1
    }

    val generation: Int get() = cache.generation

    /** True once the string has been decoded, whether to a bitmap or to null. */
    fun isDecoded(key: String): Boolean = cache.get(key) != null

    /** The decoded bitmap, or null if undecoded or known not to decode. */
    fun bitmap(key: String): ImageBitmap? = cache.get(key)?.bitmap

    fun put(key: String, bitmap: ImageBitmap?, startedAt: Int) {
        cache.put(key, Entry(bitmap), startedAt)
    }
}

private fun decodeAvatar(avatarString: String): ImageBitmap? {
    return try {
        val commaIdx = avatarString.indexOf(',')
        val b64 = if (commaIdx != -1) avatarString.substring(commaIdx + 1) else avatarString
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

@Composable
fun rememberAvatarBitmap(avatarString: String?): ImageBitmap? {
    val key = avatarString?.trim()?.takeUnless { it.isEmpty() }
    // A cache hit renders in the first frame; a miss shows the initials
    // placeholder until the off-thread decode completes.
    val cached = key?.let { AvatarBitmapCache.bitmap(it) }
    var bitmap by remember(key) { mutableStateOf(cached) }
    LaunchedEffect(key) {
        if (key != null && !AvatarBitmapCache.isDecoded(key)) {
            val startedAt = AvatarBitmapCache.generation
            val decoded = withContext(Dispatchers.Default) { decodeAvatar(key) }
            AvatarBitmapCache.put(key, decoded, startedAt)
            bitmap = decoded
        }
    }
    return bitmap
}

/**
 * Background and initials colours for a name. Dark is the web's hsl(h 30% 25%) and
 * hsl(h 40% 75%); light swaps the two lightnesses so the initials keep their contrast
 * on a pale ground, as desktop's `display::avatar_colours` does.
 */
fun avatarColours(name: String, dark: Boolean): Pair<Color, Color> {
    var hash = 0
    for (c in name) {
        hash = c.code + ((hash shl 5) - hash)
    }
    val hue = (kotlin.math.abs(hash) % 360).toFloat()
    fun hsl(saturation: Float, lightness: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(hue, saturation, lightness)))
    return if (dark) hsl(0.30f, 0.25f) to hsl(0.40f, 0.75f) else hsl(0.40f, 0.85f) to hsl(0.45f, 0.28f)
}

/** First letters of the first and last words, or the first character, or "?". */
fun initialsOf(name: String): String {
    val parts = name.trim().split(Regex("\\s+"))
    return if (parts.size >= 2) {
        "${parts.first().take(1)}${parts.last().take(1)}".uppercase()
    } else {
        name.take(1).uppercase().ifBlank { "?" }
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

    val dark = SealbookTheme.colors.isDark
    val (bgHsl, textHsl) = remember(name, dark) { avatarColours(name, dark) }

    val initials = remember(name) { initialsOf(name) }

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
                    .border(1.dp, DividerStrong, CircleShape),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(bgHsl)
                    .border(1.dp, DividerStrong.copy(alpha = 0.5f), CircleShape),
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
