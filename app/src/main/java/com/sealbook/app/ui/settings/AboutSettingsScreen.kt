package com.sealbook.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.viewmodel.AuthViewModel
import java.text.DateFormat
import java.util.Date

/** The version, the licences, and the server this device uses with how its certificate is trusted. */
@Composable
fun AboutSettingsScreen(session: Session, authViewModel: AuthViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val uiState by authViewModel.uiState.collectAsState()
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    val server = session.state.server
    val remembered = remember(server) { authViewModel.rememberedCertificate(server) }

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

            VaultSettingsCard(title = "Server") {
                Text(server, color = TextPrimary, fontSize = FontSize.Body)
                val ca = uiState.customCa
                when {
                    ca != null -> {
                        Muted("Trusted through the certificate you added:")
                        Text(ca.subject, color = TextPrimary, fontSize = FontSize.Body)
                        Fingerprint(ca.fingerprint)
                        val expired = ca.notAfter.before(Date())
                        val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(ca.notAfter)
                        Text(
                            if (expired) "Expired $date" else "Expires $date",
                            color = if (expired) Danger else TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    remembered != null -> {
                        Muted("This device remembers the server's certificate and asks you if it changes:")
                        Fingerprint(remembered)
                    }
                    else -> Muted("No certificate is saved for this server.")
                }
                Muted("To change the server or its certificate, lock Sealbook and open the server settings.")
            }
        }
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, color = TextMuted, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Fingerprint(value: String) {
    Text(value, color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = FontSize.Caption)
}
