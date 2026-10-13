package com.sealbook.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.navigation.SealbookNavGraph
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.viewmodel.AuthViewModel

// FragmentActivity rather than ComponentActivity: BiometricPrompt hosts itself in a
// fragment, so fingerprint unlock needs a fragment manager here.
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            // The accent is an account setting, so it arrives with the vault
            // rather than at startup, and re-tints the tree when it does.
            val settings by AccountSettingsStore.settings.collectAsState()
            SealbookTheme(accent = settings.accent) {
                val navController = rememberNavController()
                val authViewModel: AuthViewModel = viewModel()
                SealbookNavGraph(
                    navController = navController,
                    authViewModel = authViewModel
                )
            }
        }
    }
}
