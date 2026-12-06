package com.sealbook.app.data.drive

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** The grid image of a file: a small JPEG that is its own blob, never the original's EXIF. */
object DriveThumbnail {

    private const val EDGE = 320
    private const val QUALITY = 70

    /** A decompression bomb is refused by its declared size, before any pixel is decoded. */
    private const val MAX_PIXELS = 100_000_000L

    class Made(val jpeg: ByteArray, val width: Int, val height: Int)

    /** Null when the file is not an image this device can decode, or is too large to. */
    fun make(resolver: ContentResolver, uri: Uri): Made? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth.toLong() * bounds.outHeight > MAX_PIXELS) return null
        val rotation = resolver.openInputStream(uri)?.use { rotationOf(it) } ?: 0
        val sample = sampleFor(bounds.outWidth, bounds.outHeight)
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val upright = if (rotation == 0) decoded else Bitmap.createBitmap(
            decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(rotation.toFloat()) }, true,
        )
        val scale = minOf(1f, EDGE.toFloat() / max(upright.width, upright.height))
        val thumb = Bitmap.createScaledBitmap(
            upright,
            max(1, (upright.width * scale).roundToInt()),
            max(1, (upright.height * scale).roundToInt()),
            true,
        )
        val out = ByteArrayOutputStream()
        thumb.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        val sideways = rotation == 90 || rotation == 270
        Made(
            out.toByteArray(),
            if (sideways) bounds.outHeight else bounds.outWidth,
            if (sideways) bounds.outWidth else bounds.outHeight,
        )
    }.getOrNull()

    internal fun sampleFor(width: Int, height: Int): Int {
        var sample = 1
        while (max(width, height) / (sample * 2) >= EDGE) sample *= 2
        return sample
    }

    private fun rotationOf(stream: java.io.InputStream): Int = runCatching {
        when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)
}
