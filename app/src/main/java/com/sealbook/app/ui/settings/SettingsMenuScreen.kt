package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.data.model.AccountSettings
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.ui.theme.*

/** The settings menu, drawn from [SettingsPage]. */
@Composable
fun SettingsMenuScreen(
    username: String,
    server: String,
    onBack: () -> Unit,
    onOpen: (SettingsPage) -> Unit,
) {
    val settings by AccountSettingsStore.settings.collectAsState()
    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(title = "Settings", onBack = onBack)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AccountHeader(
                username = username,
                server = server,
                onClick = { onOpen(SettingsPage.PROFILE) },
            )
            SettingsPage.menu(settings).forEach { (group, pages) ->
                MenuGroupLabel(group.title)
                MenuGroup {
                    pages.forEachIndexed { index, page ->
                        if (index > 0) MenuDivider()
                        MenuRow(
                            icon = page.icon,
                            title = page.title,
                            description = page.description,
                            trailing = trailingFor(page, settings),
                            onClick = { onOpen(page) },
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

/** The current choice, for the pages that have one worth showing in the menu. */
private fun trailingFor(page: SettingsPage, settings: AccountSettings): (@Composable () -> Unit)? = when (page) {
    SettingsPage.FEATURES -> {
        { TrailingText("${settings.enabled.size} of ${FeatureKey.entries.size} on") }
    }
    SettingsPage.APPEARANCE -> {
        {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TrailingText(settings.accent.label)
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(accentSwatch(settings.accent, SealbookTheme.colors.isDark))
                )
            }
        }
    }
    else -> null
}
