package com.sealbook.app.ui.components

import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.sealbook.app.data.storage.ScreenshotStore

private var secretsShown by mutableIntStateOf(0)

/** Blocks screenshots while it is on screen, even when the user has allowed them. */
@Composable
fun BlockScreenshots() {
    DisposableEffect(Unit) {
        secretsShown++
        onDispose { secretsShown-- }
    }
}

/**
 * For a dialog that shows or asks for a secret. A dialog has a window of its own,
 * which otherwise follows the one behind it.
 */
val SecretDialogProperties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)

/** Keeps [window] out of screenshots, recordings and casts unless they are allowed. */
@Composable
fun GuardScreenshots(window: Window) {
    val allowed by ScreenshotStore.allowed.collectAsState()
    val blocked = !allowed || secretsShown > 0
    DisposableEffect(window, blocked) {
        if (blocked) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {}
    }
}
