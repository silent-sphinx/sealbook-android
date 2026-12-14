package com.sealbook.app.ui.drive

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.theme.Faint
import com.sealbook.app.ui.theme.SealbookTheme

/**
 * A file's grid image: its preview blob when it has one, otherwise a type icon.
 * The preview is a few KB, fetched on first sight and kept in memory only.
 */
@Composable
fun DriveThumb(session: Session, file: DriveFile, modifier: Modifier = Modifier, iconSize: Int = 28) {
    val preview = file.preview
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, preview?.id) {
        value = preview?.let { entry ->
            runCatching {
                val bytes = AttachmentClient(session).download(entry)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(modifier = modifier.background(SealbookTheme.colors.hover), contentAlignment = Alignment.Center) {
        val shown = bitmap
        if (shown != null) {
            Image(
                bitmap = shown,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = if (file.mimeType.startsWith("image/")) Icons.Default.Image else Icons.AutoMirrored.Filled.InsertDriveFile,
                contentDescription = null,
                tint = Faint,
                modifier = Modifier.size(iconSize.dp),
            )
        }
    }
}
