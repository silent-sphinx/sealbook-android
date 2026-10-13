package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AccountSettingsViewModel
import com.sealbook.app.viewmodel.AccountSettingsViewModelFactory

/**
 * The accent the vault tints both clients with.
 *
 * The one appearance preference that syncs, so a change here shows up on the
 * web client too. Section toggles and the per-section preferences it once sat
 * beside now live in their own screens, matching the web client's layout.
 */
@Composable
fun AppearanceSettingsScreen(
    session: Session,
    onBack: () -> Unit,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val settings by viewModel.settings.collectAsState()
    val uiState by viewModel.uiState.collectAsState()

    Scaffold(
        containerColor = Background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(Background)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Text("Appearance", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
            }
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
            uiState.errorMessage?.let { message ->
                VaultSettingsNotice(message = message, tone = Danger, onDismiss = viewModel::clearMessages)
            }
            uiState.successMessage?.let { message ->
                VaultSettingsNotice(message = message, tone = Success, onDismiss = viewModel::clearMessages)
            }

            VaultSettingsCard(title = "Accent", subtitle = "Tints this app and the web client.") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccentKey.entries.forEach { accent ->
                        val selected = settings.accent == accent
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(accent.base))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) TextPrimary else Line,
                                    shape = CircleShape,
                                )
                                .clickable { viewModel.setAccent(accent) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = accent.label,
                                    tint = Background,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
