package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SegmentedControl
import com.sealbook.app.data.storage.ThemeMode
import com.sealbook.app.data.storage.ThemeModeStore
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.components.Tone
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
            SealbookTopBar(title = "Appearance", onBack = onBack)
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
                VaultSettingsNotice(message = message, tone = Tone.Error, onDismiss = viewModel::clearMessages)
            }
            uiState.successMessage?.let { message ->
                VaultSettingsNotice(message = message, tone = Tone.Success, onDismiss = viewModel::clearMessages)
            }

            val mode by ThemeModeStore.mode.collectAsState()
            VaultSettingsCard(title = "Theme", subtitle = "On this device only.") {
                SegmentedControl(
                    options = ThemeMode.entries,
                    selected = mode,
                    label = { it.label },
                    onSelect = ThemeModeStore::save,
                )
            }

            VaultSettingsCard(title = "Accent", subtitle = "Tints Sealbook on every device.") {
                Column(
                    modifier = Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(Space.Sm),
                ) {
                    AccentKey.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.Sm)) {
                            row.forEach { accent ->
                                AccentTile(
                                    accent = accent,
                                    selected = settings.accent == accent,
                                    onClick = { viewModel.setAccent(accent) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(Space.Lg))
                AccentSample()
            }
        }
    }
}

@Composable
private fun AccentTile(
    accent: AccentKey,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = Radius.Md
    Row(
        modifier = modifier
            .heightIn(min = Control.TouchTarget)
            .clip(shape)
            .background(if (selected) AccentFaint else Color.Transparent)
            .border(1.dp, if (selected) AccentLine else SealbookTheme.colors.dividerStrong, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = Space.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.Xs),
    ) {
        Box(
            modifier = Modifier
                .size(IconSize.Sm)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            accentSwatch(accent, SealbookTheme.colors.isDark),
                            accentSwatchDim(accent, SealbookTheme.colors.isDark),
                        ),
                    ),
                ),
        )
        Text(
            text = accent.label,
            color = TextPrimary,
            fontSize = FontSize.Body,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(Icons.Default.Check, contentDescription = null, tint = Accent, modifier = Modifier.size(IconSize.Sm))
        }
    }
}

/**
 * The accent in use on a primary action, a selection, a switch and a link, next
 * to the destructive colour, so that Rose and Amber users can see danger stays
 * distinct from their choice.
 */
@Composable
private fun AccentSample() {
    Column(verticalArrangement = Arrangement.spacedBy(Space.Md)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Space.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .height(Control.Regular)
                    .clip(Radius.Md)
                    .background(Accent)
                    .padding(horizontal = Space.Lg),
                contentAlignment = Alignment.Center,
            ) {
                Text("Save", color = OnAccent, fontSize = FontSize.Body, fontWeight = FontWeight.SemiBold)
            }
            Box(
                modifier = Modifier
                    .height(Control.Regular)
                    .clip(Radius.Md)
                    .background(AccentSoft)
                    .padding(horizontal = Space.Md),
                contentAlignment = Alignment.Center,
            ) {
                Text("Selected", color = Accent, fontSize = FontSize.Body, fontWeight = FontWeight.Medium)
            }
            Text("Link", color = Accent, fontSize = FontSize.Body, fontWeight = FontWeight.Medium)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(Space.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(
                checked = true,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = OnAccent),
            )
            Spacer(modifier = Modifier.weight(1f))
            Icon(Icons.Default.Delete, contentDescription = null, tint = Danger, modifier = Modifier.size(IconSize.Sm))
            Text("Move to trash", color = Danger, fontSize = FontSize.Body, fontWeight = FontWeight.Medium)
        }
    }
}
