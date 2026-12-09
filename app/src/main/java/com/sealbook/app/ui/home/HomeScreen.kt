package com.sealbook.app.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import com.sealbook.app.ui.components.EmptyState
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

fun greeting(hour: Int): String = when (hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

/** The landing screen. Stage 4 of the redesign fills it with the overview. */
@Composable
fun HomeScreen() {
    val now = remember { LocalDateTime.now() }
    val locale = LocalConfiguration.current.locales[0]
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            SealbookTopBar(title = greeting(now.hour)) {
                Text(
                    now.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale)),
                    color = TextMuted,
                    fontSize = FontSize.Small,
                    modifier = Modifier.padding(start = Space.Xl, bottom = Space.Sm),
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            EmptyState(
                icon = Icons.Default.Home,
                title = "Your overview is on its way",
                body = "What's coming up, what's due and what you added lately will show here.",
            )
        }
    }
}
