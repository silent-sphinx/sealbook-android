package com.sealbook.app.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.concurrent.Executors

/** What a scanned pairing code starts with. Mirrors `PAIR_QR_PREFIX` in sealbook-crypto. */
const val PAIR_QR_PREFIX = "SEALBOOK-PAIR:"

/** The modules of a QR code: medium error correction and a two-module border. */
fun pairingQrMatrix(text: String): BitMatrix =
    QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2),
    )

/** The words a scanned pairing QR holds, lowercase and space-separated. */
fun pairingWordsFromScan(text: String): String {
    val body = if (text.uppercase().startsWith(PAIR_QR_PREFIX)) text.substring(PAIR_QR_PREFIX.length) else text
    return body.lowercase().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
}

/**
 * A QR code, dark on a white tile whatever the theme, since a camera needs
 * dark-on-light.
 */
@Composable
fun PairingQrCode(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { pairingQrMatrix(text) }
    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .semantics { contentDescription = "Pairing code as a QR code" },
    ) {
        val module = size.width / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) {
                    drawRect(Color(0xFF111111), Offset(x * module, y * module), Size(module, module))
                }
            }
        }
    }
}

/**
 * Reads a pairing QR code from the back camera, decoding frames with zxing so
 * it works without Play services. Only a code that starts the way a Sealbook
 * pairing code does is handed on.
 */
@Composable
fun PairingQrScanner(onScan: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnScan by rememberUpdatedState(onScan)
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        refused = !ok
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        Text(
            if (refused) "Camera access was not allowed. Type the eight words instead."
            else "Allow camera access to scan the code.",
            style = MaterialTheme.typography.bodySmall,
            modifier = modifier.padding(8.dp),
        )
        return
    }

    val previewView = remember { PreviewView(context) }
    val analysis = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var done = false
        providerFuture.addListener({
            val cameras = providerFuture.get()
            provider = cameras
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val reader = QRCodeReader()
            val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))
            val analyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analyzer.setAnalyzer(analysis) { image ->
                val text = decode(reader, hints, image)
                if (text != null && !done && text.uppercase().startsWith(PAIR_QR_PREFIX)) {
                    done = true
                    ContextCompat.getMainExecutor(context).execute { currentOnScan(text) }
                }
            }
            cameras.unbindAll()
            cameras.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analyzer)
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            provider?.unbindAll()
            analysis.shutdown()
        }
    }
    Box(modifier = modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
    }
}

/** The text of a QR code in the frame's luminance plane, or null if there is none. */
private fun decode(reader: QRCodeReader, hints: Map<DecodeHintType, Any>, image: ImageProxy): String? =
    image.use {
        val plane = it.planes[0]
        val buffer = plane.buffer
        val bytes = ByteArray(buffer.remaining()).also { out -> buffer.get(out) }
        val source = PlanarYUVLuminanceSource(
            bytes, plane.rowStride, it.height, 0, 0, it.width, it.height, false,
        )
        try {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        } catch (_: NotFoundException) {
            // Most frames hold no code, or not a whole one; the next frame is tried.
            null
        } catch (_: com.google.zxing.ChecksumException) {
            null
        } catch (_: com.google.zxing.FormatException) {
            null
        } finally {
            reader.reset()
        }
    }
