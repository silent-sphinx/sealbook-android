package com.sealbook.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.components.SbCard
import com.sealbook.app.ui.components.SbCardHeader
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.hexColor
import com.sealbook.app.ui.contacts.ContactAvatar
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.DividerStrong
import com.sealbook.app.ui.theme.Faint
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.Surface
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.ui.theme.toneOnSurface
import com.sealbook.app.viewmodel.HomeViewModel
import com.sealbook.app.viewmodel.HomeViewModelFactory
import com.sealbook.app.viewmodel.PendingNoteOpen
import java.time.LocalTime
import kotlinx.coroutines.delay

/**
 * The landing screen, after desktop's Overview: what is coming up and what changed
 * lately. Read-only; every tile, card and row opens its section, and a note its editor.
 */
@Composable
fun HomeScreen(
    session: Session,
    onOpen: (FeatureKey) -> Unit,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModelFactory(session)),
) {
    val state by viewModel.uiState.collectAsState()
    // Keeps the day, greeting and overdue line current while Home stays open.
    LaunchedEffect(Unit) {
        while (true) {
            viewModel.tick()
            delay(60_000)
        }
    }
    val overview = state.overview ?: Overview()

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            SealbookTopBar(
                title = overview.greeting.ifEmpty { greeting(LocalTime.now().hour) },
                subtitle = overview.dateLine.ifEmpty { null },
                large = true,
                // The opening page carries its own spinner.
                busy = state.loading && state.overview != null,
            )
        },
    ) { padding ->
        if (state.overview == null) {
            VaultOpening(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = Space.Xxl),
            verticalArrangement = Arrangement.spacedBy(Space.Md),
        ) {
            if (overview.stats.isNotEmpty()) {
                item { StatTiles(overview.stats, onOpen) }
            }
            if (overview.stats.any { it.feature == FeatureKey.CALENDAR }) {
                item { ComingUp(overview, onOpen = { onOpen(FeatureKey.CALENDAR) }) }
            }
            if (overview.stats.any { it.feature == FeatureKey.TASKS }) {
                item { DueSoon(overview, onOpen = { onOpen(FeatureKey.TASKS) }) }
            }
            if (overview.stats.any { it.feature == FeatureKey.CONTACTS }) {
                item { Dates(overview, onOpen = { onOpen(FeatureKey.CONTACTS) }) }
            }
            if (overview.stats.any { it.feature == FeatureKey.NOTES }) {
                item {
                    RecentCard(
                        "Recent notes", Icons.AutoMirrored.Filled.StickyNote2, "Notes", overview.notes, "No notes yet",
                        onOpenRow = { id ->
                            PendingNoteOpen.id.value = id
                            onOpen(FeatureKey.NOTES)
                        },
                    ) {
                        onOpen(FeatureKey.NOTES)
                    }
                }
            }
            if (overview.stats.any { it.feature == FeatureKey.BOOKMARKS }) {
                item {
                    RecentCard("Recent bookmarks", Icons.Default.Bookmarks, "Bookmarks", overview.bookmarks, "No bookmarks yet") {
                        onOpen(FeatureKey.BOOKMARKS)
                    }
                }
            }
            if (overview.stats.any { it.feature == FeatureKey.DRIVE }) {
                item {
                    RecentCard("Recent files", Icons.Default.Folder, "Drive", overview.files, "No files yet") {
                        onOpen(FeatureKey.DRIVE)
                    }
                }
            }
        }
    }
}

/** Shown until this device's copy is read, rather than an overview that would list every section as empty. */
@Composable
private fun VaultOpening(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(Space.Xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(Surface)
                .border(1.dp, DividerStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = TextMuted, modifier = Modifier.size(28.dp))
        }
        Spacer(modifier = Modifier.height(Space.Lg))
        Text("Decrypting your vault", color = TextPrimary, fontSize = FontSize.Title, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(Space.Xs))
        Text(
            "Your data is only ever decrypted on this device. A large vault can take a few seconds.",
            color = TextMuted,
            fontSize = FontSize.Caption,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(Space.Xl))
        CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun StatTiles(stats: List<OverviewStat>, onOpen: (FeatureKey) -> Unit) {
    val colors = SealbookTheme.colors
    LazyRow(
        contentPadding = PaddingValues(horizontal = Space.Lg),
        horizontalArrangement = Arrangement.spacedBy(Space.Sm),
    ) {
        items(stats, key = { it.feature.key }) { stat ->
            Column(
                modifier = Modifier
                    .width(132.dp)
                    .clip(Radius.Md)
                    .background(colors.panelTint)
                    .border(1.dp, colors.divider, Radius.Md)
                    .clickable(role = Role.Button) { onOpen(stat.feature) }
                    .padding(horizontal = Space.Md, vertical = 10.dp),
            ) {
                Text(stat.label, color = TextMuted, fontSize = FontSize.Caption, maxLines = 1)
                Text(
                    stat.value.toString(),
                    color = TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    stat.detail,
                    color = if (stat.warn) Danger else TextMuted,
                    fontSize = FontSize.Label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A card on Home, with the link to its section in the header. */
@Composable
private fun HomeCard(
    title: String,
    icon: ImageVector,
    link: String,
    onOpen: () -> Unit,
    content: @Composable () -> Unit,
) {
    SbCard(modifier = Modifier.padding(horizontal = Space.Lg)) {
        SbCardHeader(title = title, icon = icon) {
            Text(
                "$link ›",
                color = Accent,
                fontSize = FontSize.Caption,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(Radius.Sm)
                    .clickable(role = Role.Button, onClick = onOpen)
                    .padding(horizontal = Space.Xs, vertical = Space.Sm),
            )
        }
        Column(modifier = Modifier.padding(start = Space.Lg, end = Space.Lg, bottom = Space.Md)) { content() }
    }
}

@Composable
private fun GroupLabel(text: String, color: Color = TextMuted) {
    Text(
        text,
        color = color,
        fontSize = FontSize.Caption,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun Quiet(text: String) {
    Text(text, color = TextMuted, fontSize = FontSize.Small, modifier = Modifier.padding(vertical = Space.Xs))
}

@Composable
private fun HomeRow(
    onClick: () -> Unit,
    minHeight: Dp = 40.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun RowScope.RowTitle(text: String) {
    Text(
        text,
        color = TextPrimary,
        fontSize = FontSize.Body,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
    )
}

@Composable
private fun RowTrailing(text: String, color: Color = TextMuted) {
    Text(text, color = color, fontSize = FontSize.Caption, maxLines = 1)
}

@Composable
private fun More(count: Int) {
    if (count > 0) Quiet("$count more")
}

@Composable
private fun ComingUp(overview: Overview, onOpen: () -> Unit) {
    val dark = SealbookTheme.colors.isDark
    HomeCard("Coming up", Icons.Default.CalendarMonth, "Calendar", onOpen) {
        overview.days.forEach { day ->
            GroupLabel(day.heading)
            if (day.rows.isEmpty()) Quiet("Nothing on")
            day.rows.forEach { event ->
                HomeRow(onClick = onOpen, minHeight = 36.dp) {
                    val tone = hexColor(event.color) ?: Accent
                    Box(
                        Modifier
                            .size(width = 3.dp, height = 18.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(toneOnSurface(tone, dark)),
                    )
                    RowTitle(event.title)
                    RowTrailing(event.time)
                }
            }
        }
        More(overview.moreEvents)
    }
}

@Composable
private fun DueSoon(overview: Overview, onOpen: () -> Unit) {
    HomeCard("Due soon", Icons.Default.Checklist, "Tasks", onOpen) {
        if (overview.taskGroups.isEmpty()) Quiet("Nothing due in the next 7 days")
        overview.taskGroups.forEach { group ->
            val tone = if (group.overdue) Danger else TextMuted
            GroupLabel(group.label, tone)
            group.rows.forEach { task ->
                HomeRow(onClick = onOpen) {
                    Box(
                        Modifier
                            .size(16.dp)
                            .border(1.5.dp, if (group.overdue) Danger else Faint, CircleShape),
                    )
                    RowTitle(task.title)
                    if (task.due.isNotEmpty()) RowTrailing(task.due, tone)
                }
            }
        }
        More(overview.moreTasks)
    }
}

@Composable
private fun Dates(overview: Overview, onOpen: () -> Unit) {
    HomeCard("Birthdays and dates", Icons.Default.Cake, "Contacts", onOpen) {
        if (overview.dates.isEmpty()) Quiet("Nothing in the next 30 days")
        overview.dates.forEach { date ->
            HomeRow(onClick = onOpen, minHeight = 48.dp) {
                ContactAvatar(name = date.name, avatar = date.avatar, size = 32.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(date.name, color = TextPrimary, fontSize = FontSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(date.detail, color = TextMuted, fontSize = FontSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RowTrailing(date.whenLabel, if (date.today) Accent else TextMuted)
            }
        }
        More(overview.moreDates)
    }
}

@Composable
private fun RecentCard(
    title: String,
    icon: ImageVector,
    link: String,
    rows: List<OverviewRecent>,
    empty: String,
    onOpenRow: ((String) -> Unit)? = null,
    onOpen: () -> Unit,
) {
    HomeCard(title, icon, link, onOpen) {
        if (rows.isEmpty()) Quiet(empty)
        rows.forEach { row ->
            HomeRow(onClick = { onOpenRow?.invoke(row.id) ?: onOpen() }, minHeight = 48.dp) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(row.title, color = TextPrimary, fontSize = FontSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(row.detail, color = TextMuted, fontSize = FontSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RowTrailing(row.date)
            }
        }
    }
}

