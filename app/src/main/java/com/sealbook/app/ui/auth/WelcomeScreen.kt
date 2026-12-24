package com.sealbook.app.ui.auth

import androidx.compose.runtime.getValue
import com.sealbook.app.ui.components.SbButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.settings.DisplayNameField
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AccountSettingsViewModel
import com.sealbook.app.viewmodel.AccountSettingsViewModelFactory

/**
 * What a new account sees once its recovery phrase is written down.
 *
 * The choices here are the ones that are awkward to discover later: what to call
 * the person, which sections the account uses, how much of a contact to keep, and
 * the accent. Each writes the same settings object the web client's welcome writes, so an account
 * set up on either client opens the same way on the other.
 *
 * Deliberately one screen rather than the web's five: creating a second address
 * book, calendar or notebook and importing a file are done from the screens
 * those things live on, which on a phone is where someone is already standing.
 */
@Composable
fun WelcomeScreen(
    session: Session,
    onDone: () -> Unit,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val settings by viewModel.settings.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val stored = settings.displayName.orEmpty()
    var name by rememberSaveable { mutableStateOf(stored) }
    val scroll = rememberScrollState()

    // The message is at the top, and the button that can cause it is at the bottom.
    LaunchedEffect(uiState.errorMessage) {
        if (uiState.errorMessage != null) scroll.animateScrollTo(0)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Welcome to Sealbook",
                    color = TextPrimary,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Your vault is ready. These settings live in the vault itself, " +
                        "so they follow you to every device and can be changed at any time in " +
                        "Settings.",
                    color = TextMuted,
                    fontSize = FontSize.Body,
                )
            }

            uiState.errorMessage?.let { message ->
                Text(message, color = Danger, fontSize = FontSize.Caption)
            }

            WelcomeCard(
                title = "What should we call you?",
                subtitle = "Optional. Sealbook greets you with it.",
            ) {
                DisplayNameField(name, onValueChange = { name = it })
            }

            WelcomeCard(
                title = "What will you keep here?",
                subtitle = "A section you switch off loses its tab. Nothing in it is deleted.",
            ) {
                FeatureKey.entries.forEach { feature ->
                    val featureEnabled = !settings.isEnabled(feature) || settings.canDisable(feature)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = settings.isEnabled(feature),
                                enabled = featureEnabled,
                                role = Role.Switch,
                                onValueChange = { viewModel.setFeature(feature, it) },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(feature.label, color = TextPrimary, fontSize = FontSize.Body, modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.isEnabled(feature),
                            onCheckedChange = null,
                            enabled = featureEnabled,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Background,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = Surface,
                            ),
                        )
                    }
                }
            }

            if (settings.isEnabled(FeatureKey.CONTACTS)) {
                WelcomeCard(
                    title = "How much of a contact?",
                    subtitle = "Detailed adds the relationship sections: how you met, interests, " +
                        "pets, career and the rest.",
                ) {
                    ContactMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = settings.contactMode == mode,
                                    role = Role.RadioButton,
                                    onClick = { viewModel.setContactMode(mode) },
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = settings.contactMode == mode,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = Accent,
                                    unselectedColor = TextMuted,
                                ),
                            )
                            Text(mode.label, color = TextPrimary, fontSize = FontSize.Body)
                        }
                    }
                }
            }

            WelcomeCard(title = "Pick a colour", subtitle = null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccentKey.entries.forEach { accent ->
                        val selected = settings.accent == accent
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(accentSwatch(accent, SealbookTheme.colors.isDark))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) TextPrimary else DividerStrong,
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

            Text(
                text = "Sealbook also has a web client and a command-line client. Pair them from " +
                    "Settings, and everything here shows up there.",
                color = TextMuted,
                fontSize = FontSize.Caption,
            )
        }

        HorizontalDivider(thickness = 1.dp, color = Divider)
        SbButton(
            text = "Start using Sealbook",
            onClick = { viewModel.setDisplayName(name, onSaved = onDone) },
            enabled = !uiState.saving,
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
                .height(48.dp),
        )
    }
}

@Composable
private fun WelcomeCard(
    title: String,
    subtitle: String?,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Radius.Lg)
            .background(Panel)
            .border(1.dp, DividerStrong, Radius.Lg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = TextPrimary, fontSize = FontSize.Title, fontWeight = FontWeight.SemiBold)
        subtitle?.let { Text(it, color = TextMuted, fontSize = FontSize.Caption) }
        content()
    }
}
