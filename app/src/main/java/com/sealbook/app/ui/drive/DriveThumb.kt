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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.drive.ThumbFetches
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.theme.Faint
import com.sealbook.app.ui.theme.SealbookTheme

/**
 * A file's grid image: its preview blob when it has one, otherwise a type icon.
 * The preview is a few KB, fetched on first sight and kept in memory, with an encrypted copy on this device.
 */
@Composable
fun DriveThumb(session: Session, thumbs: ThumbFetches, file: DriveFile, modifier: Modifier = Modifier, iconSize: Int = 28) {
    val preview = file.preview
    val round by thumbs.round.collectAsState()
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, preview?.id, round) {
        // A retry leaves one that is already showing alone.
        if (preview == null || value != null) return@produceState
        value = thumbs.get(preview.id) {
            val bytes = AttachmentClient(session).download(preview, thumbnail = true)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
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
