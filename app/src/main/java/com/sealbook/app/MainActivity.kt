package com.sealbook.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.compose.rememberNavController
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.data.storage.ThemeModeStore
import com.sealbook.app.navigation.SealbookNavGraph
import com.sealbook.app.transfers.TransferService
import com.sealbook.app.ui.components.GuardScreenshots
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.viewmodel.AuthViewModel
import kotlinx.coroutines.flow.MutableStateFlow

// FragmentActivity rather than ComponentActivity: BiometricPrompt hosts itself in a
// fragment, so fingerprint unlock needs a fragment manager here.
class MainActivity : FragmentActivity() {
    private val authViewModel: AuthViewModel by viewModels()

    /** Asked for by a notification, and kept until the vault is open. */
    private val driveWanted = MutableStateFlow(false)

    override fun onUserInteraction() {
        super.onUserInteraction()
        authViewModel.noteInteraction()
    }

    override fun onStart() {
        super.onStart()
        authViewModel.lockIfIdle()
        TransferService.onAppShown(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_DRIVE) driveWanted.value = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Before anything is drawn. GuardScreenshots lifts it if the user allows screenshots.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // The recent apps list would go on showing the vault after a lock.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        if (savedInstanceState == null && intent.action == ACTION_DRIVE) driveWanted.value = true

        setContent {
            GuardScreenshots(window)
            // The accent is an account setting, so it arrives with the vault
            // rather than at startup, and re-tints the tree when it does.
            val settings by AccountSettingsStore.settings.collectAsState()
            val mode by ThemeModeStore.mode.collectAsState()
            val dark = mode.resolve(isSystemInDarkTheme())
            // Bar icons follow the app's mode, which may differ from the device's.
            DisposableEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                onDispose {}
            }
            SealbookTheme(accent = settings.accent, dark = dark) {
                val navController = rememberNavController()
                SealbookNavGraph(
                    navController = navController,
                    authViewModel = authViewModel,
                    driveWanted = driveWanted,
                )
            }
        }
    }

    companion object {
        private const val ACTION_DRIVE = "com.sealbook.app.OPEN_DRIVE"

        /** Shows Drive, in the activity that is already there if there is one. */
        fun openingDrive(context: Context): Intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_DRIVE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
