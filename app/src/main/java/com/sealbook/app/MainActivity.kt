package com.sealbook.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import com.sealbook.app.navigation.SealbookNavGraph
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.viewmodel.AuthViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        try {
            System.loadLibrary("sealbook_android")
        } catch (_: UnsatisfiedLinkError) {
            // Handled by UniFFI fallback loader
        }

        setContent {
            SealbookTheme {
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
