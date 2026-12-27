package com.sealbook.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.viewmodel.AuthViewModel
import java.text.DateFormat
import java.util.Date

/** The server this device uses and how its certificate is trusted. */
@Composable
fun ServerCertificateScreen(session: Session, authViewModel: AuthViewModel, onBack: () -> Unit) {
    val uiState by authViewModel.uiState.collectAsState()
    val server = session.state.server
    val remembered = remember(server) { authViewModel.rememberedCertificate(server) }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(title = SettingsPage.SERVER.title, onBack = onBack)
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
            VaultSettingsCard(title = "Server") {
                Text(server, color = TextPrimary, fontSize = FontSize.Body)
            }

            val ca = uiState.customCa
            when {
                ca != null -> VaultSettingsCard(
                    title = "Certificate",
                    subtitle = "This device trusts the server through the certificate you added.",
                ) {
                    Text(ca.subject, color = TextPrimary, fontSize = FontSize.Body)
                    Fingerprint(ca.fingerprint)
                    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(ca.notAfter)
                    if (ca.notAfter.before(Date())) {
                        VaultSettingsNotice(
                            "This certificate expired on $date. Renew it on the server, then add the new one.",
                            tone = Tone.Warning,
                        )
                    } else {
                        Text("Expires $date", color = TextMuted, fontSize = FontSize.Caption)
                    }
                }
                remembered != null -> VaultSettingsCard(
                    title = "Certificate",
                    subtitle = "This device remembers the server's certificate, and asks you if it changes.",
                ) {
                    Fingerprint(remembered)
                }
                else -> VaultSettingsCard(
                    title = "Certificate",
                    subtitle = "No certificate is saved for this server.",
                ) {}
            }

            VaultSettingsNotice(
                "To change the server or its certificate, lock Sealbook and open the server settings.",
                tone = Tone.Info,
            )
        }
    }
}

@Composable
private fun Fingerprint(value: String) {
    Text(value, color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = FontSize.Caption)
}
