package com.sealbook.app.data.note

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** The web's `optimizeAttachmentThumbnail`: a small preview that rides inside the sealed note. */
object PhotoPreview {

    private const val EDGE = 512
    private const val QUALITY = 70

    data class Preview(val thumbnail: String, val width: Int, val height: Int)

    /** Null when the bytes are not an image this device can decode. */
    fun make(bytes: ByteArray): Preview? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= EDGE) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val rotation = rotationOf(bytes)
        val upright = if (rotation == 0) decoded else {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
        }
        val scale = minOf(1f, EDGE.toFloat() / max(upright.width, upright.height))
        val thumb = Bitmap.createScaledBitmap(
            upright,
            max(1, (upright.width * scale).roundToInt()),
            max(1, (upright.height * scale).roundToInt()),
            true,
        )

        val out = ByteArrayOutputStream()
        val (format, mime) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY to "image/webp"
        } else {
            Bitmap.CompressFormat.JPEG to "image/jpeg"
        }
        thumb.compress(format, QUALITY, out)
        val sideways = rotation == 90 || rotation == 270
        return Preview(
            thumbnail = "data:$mime;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP),
            width = if (sideways) bounds.outHeight else bounds.outWidth,
            height = if (sideways) bounds.outWidth else bounds.outHeight,
        )
    }

    private fun rotationOf(bytes: ByteArray): Int = runCatching {
        when (ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    /** Decodes a `data:` thumbnail, or null for anything else. */
    fun decodeDataUrl(url: String?): Bitmap? {
        if (url == null || !url.startsWith("data:image/")) return null
        val comma = url.indexOf(',')
        if (comma == -1 || !url.substring(0, comma).endsWith(";base64")) return null
        return runCatching {
            val data = Base64.decode(url.substring(comma + 1), Base64.DEFAULT)
            BitmapFactory.decodeByteArray(data, 0, data.size)
        }.getOrNull()
    }

    /** A full photo, decoded no larger than [maxEdge] and turned upright. */
    fun decodeFull(bytes: ByteArray, maxEdge: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val rotation = rotationOf(bytes)
        if (rotation == 0) return decoded
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
    }
}
