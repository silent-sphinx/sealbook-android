package com.sealbook.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.theme.Background

/** The version and the licences. */
@Composable
fun AboutSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(title = SettingsPage.ABOUT.title, onBack = onBack)
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            VaultSettingsCard(title = "Sealbook", subtitle = "Version $version") {}

            VaultSettingsCard(
                title = "Licences",
                subtitle = "Sealbook is licensed under the Apache License 2.0. It uses the Inter and " +
                    "JetBrains Mono typefaces, under the SIL Open Font License 1.1.",
            ) {}
        }
    }
}
