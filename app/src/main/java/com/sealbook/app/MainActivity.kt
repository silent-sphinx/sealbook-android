package com.sealbook.app

import android.graphics.Color
import android.os.Bundle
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
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.viewmodel.AuthViewModel

// FragmentActivity rather than ComponentActivity: BiometricPrompt hosts itself in a
// fragment, so fingerprint unlock needs a fragment manager here.
class MainActivity : FragmentActivity() {
    private val authViewModel: AuthViewModel by viewModels()

    override fun onUserInteraction() {
        super.onUserInteraction()
        authViewModel.noteInteraction()
    }

    override fun onStart() {
        super.onStart()
        authViewModel.lockIfIdle()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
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
                    authViewModel = authViewModel
                )
            }
        }
    }
}
