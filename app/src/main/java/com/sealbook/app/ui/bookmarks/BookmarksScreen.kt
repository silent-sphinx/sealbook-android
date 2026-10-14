package com.sealbook.app.ui.bookmarks

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.components.SealbookLockButton
import com.sealbook.app.ui.components.SealbookRefreshAction
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SealbookTabBar
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.BookmarksViewModel
import com.sealbook.app.viewmodel.BookmarksViewModelFactory

/**
 * The bookmarks list.
 *
 * Shares its chrome with the other screens: search is a panel under the header
 * rather than a permanent field, the collection filter is a sheet behind one
 * header button, and the one way to add something is the floating square.
 *
 * A bookmark is a handful of short fields, so it is edited in a sheet over the
 * list rather than in a screen of its own as a note is, and saved with a button
 * rather than autosaved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen(
    session: Session,
    onLock: () -> Unit,
    onSettings: () -> Unit,
    onNavigateTab: (SealbookTab) -> Unit,
    viewModel: BookmarksViewModel = viewModel(factory = BookmarksViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    var showSearch by remember { mutableStateOf(false) }
    var showCollectionSheet by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Bookmark?>(null) }
    var moveTarget by remember { mutableStateOf<Bookmark?>(null) }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(
                title = "Bookmarks",
                username = session.state.username,
                offline = session.offline,
                actions = {
                    SealbookTopBarAction(
                        icon = Icons.Default.Search,
                        contentDescription = "Search bookmarks",
                        onClick = {
                            showSearch = !showSearch
                            if (!showSearch) viewModel.setSearchQuery("")
                        },
                    )
                    SealbookTopBarAction(
                        icon = Icons.Default.Folder,
                        contentDescription = "Collections",
                        onClick = { showCollectionSheet = true },
                    )
                    SealbookTopBarAction(
                        icon = Icons.Default.Settings,
                        contentDescription = "Settings",
                        onClick = onSettings,
                    )
                    SealbookRefreshAction(busy = uiState.isLoading, onClick = viewModel::loadVault)
                    SealbookLockButton(onClick = onLock)
                },
                content = {
                    AnimatedVisibility(visible = showSearch) {
                        BookmarkSearchField(
                            query = uiState.searchQuery,
                            onQueryChange = viewModel::setSearchQuery,
                            onClose = {
                                showSearch = false
                                viewModel.setSearchQuery("")
                            },
                        )
                    }
                    CollectionFilterRow(
                        collections = uiState.collections,
                        selectedId = uiState.selectedCollectionId,
                        counts = remember(uiState.bookmarks) {
                            uiState.bookmarks.groupingBy {
                                BookmarkSerialization.resolveCollectionId(it.collectionId)
                            }.eachCount()
                        },
                        total = uiState.bookmarks.size,
                        onSelect = viewModel::selectCollection,
                    )
                    val tags = remember(uiState.bookmarks) { uiState.tags }
                    if (tags.isNotEmpty()) {
                        TagFilterRow(
                            tags = tags,
                            selected = uiState.selectedTag,
                            onSelect = viewModel::selectTag,
                        )
                    }
                },
            )
        },
        bottomBar = {
            SealbookTabBar(
                current = SealbookTab.BOOKMARKS,
                onSelect = { tab -> if (tab != SealbookTab.BOOKMARKS) onNavigateTab(tab) },
            )
        },
        floatingActionButton = {
            Box(
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Accent)
                    .clickable { viewModel.newBookmark() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "New bookmark",
                    tint = Background,
                    modifier = Modifier.size(26.dp),
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            uiState.errorMessage?.let { message ->
                BookmarkBanner(message = message, tone = Danger, icon = Icons.Default.ErrorOutline) {
                    viewModel.clearMessages()
                }
            }
            uiState.successMessage?.let { message ->
                BookmarkBanner(message = message, tone = Success, icon = Icons.Default.CheckCircle) {
                    viewModel.clearMessages()
                }
            }

            val rows = remember(
                uiState.bookmarks,
                uiState.searchQuery,
                uiState.selectedCollectionId,
                uiState.selectedTag,
                uiState.collections,
            ) { uiState.visibleBookmarks }

            if (rows.isEmpty()) {
                BookmarksEmptyState(
                    filtered = uiState.searchQuery.isNotBlank() || uiState.selectedTag != null,
                    loading = uiState.isLoading,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 92.dp),
                ) {
                    items(rows, key = { it.id }) { bookmark ->
                        BookmarkRow(
                            bookmark = bookmark,
                            collections = uiState.collections,
                            showCollection = uiState.selectedCollectionId == ALL_COLLECTIONS,
                            onOpen = { openUrl(context, bookmark.url) },
                            onEdit = { viewModel.editBookmark(bookmark) },
                            onCopy = {
                                copyUrl(context, bookmark.url)
                                viewModel.clearMessages()
                            },
                            onMove = { moveTarget = bookmark },
                            onDelete = { toDelete = bookmark },
                        )
                        HorizontalDivider(thickness = 1.dp, color = Line)
                    }
                }
            }
        }
    }

    val draft = uiState.draft
    if (draft != null) {
        BookmarkFormSheet(
            draft = draft,
            collections = uiState.collections,
            saving = uiState.savingDraft,
            onEdit = viewModel::editDraft,
            onSave = viewModel::saveDraft,
            onDismiss = viewModel::closeForm,
        )
    }

    if (showCollectionSheet) {
        CollectionSheet(
            collections = uiState.collections,
            bookmarks = uiState.bookmarks,
            onDismiss = { showCollectionSheet = false },
            onCreate = viewModel::createCollection,
            onRename = viewModel::renameCollection,
            onMove = viewModel::moveCollection,
            onDelete = viewModel::deleteCollection,
        )
    }

    moveTarget?.let { bookmark ->
        MoveBookmarkDialog(
            bookmark = bookmark,
            collections = uiState.collections,
            onConfirm = { collectionId ->
                viewModel.moveToCollection(bookmark, collectionId)
                moveTarget = null
            },
            onDismiss = { moveTarget = null },
        )
    }

    toDelete?.let { bookmark ->
        DeleteBookmarkDialog(
            bookmark = bookmark,
            onConfirm = {
                viewModel.deleteBookmark(bookmark)
                toDelete = null
            },
            onDismiss = { toDelete = null },
        )
    }
}

/**
 * Hands the address to the browser.
 *
 * The URL is opened only when the user asks: nothing in Sealbook resolves a
 * saved address on its own, because that would tell the site in it that this
 * account holds it.
 */
private fun openUrl(context: Context, url: String) {
    val normalized = BookmarkSerialization.normalizeUrl(url)
    if (normalized.isEmpty()) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
    } catch (_: ActivityNotFoundException) {
        // A device with no browser for the scheme: the row stays where it is
        // rather than the tap crashing the screen.
    }
}

private fun copyUrl(context: Context, url: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(
        ClipData.newPlainText("Bookmark", BookmarkSerialization.normalizeUrl(url)),
    )
}

@Composable
private fun BookmarkSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        placeholder = { Text("Search bookmarks", color = TextMuted, fontSize = 14.sp) },
        singleLine = true,
        leadingIcon = {
            Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
        },
        trailingIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close search", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {}),
        colors = bookmarkFieldColors(),
        shape = RoundedCornerShape(10.dp),
    )
}

@Composable
private fun CollectionFilterRow(
    collections: List<BookmarkCollection>,
    selectedId: String,
    counts: Map<String, Int>,
    total: Int,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(
            label = "All",
            count = total,
            selected = selectedId == ALL_COLLECTIONS,
            tone = TextMuted,
            onClick = { onSelect(ALL_COLLECTIONS) },
        )
        collections.forEach { collection ->
            FilterChip(
                label = collection.name,
                count = counts[collection.id] ?: 0,
                selected = selectedId == collection.id,
                tone = Color(BookmarkSerialization.collectionTone(collection.id)),
                onClick = { onSelect(collection.id) },
            )
        }
    }
}

@Composable
private fun TagFilterRow(tags: List<String>, selected: String?, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp)
            .padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tags.forEach { tag ->
            val active = tag.equals(selected, ignoreCase = true)
            Text(
                text = "#$tag",
                color = if (active) Accent else TextMuted,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) AccentGlow else Surface)
                    .clickable { onSelect(tag) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun FilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    tone: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentGlow else Surface)
            .border(1.dp, if (selected) AccentDim else Line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(tone))
        Text(
            text = label,
            color = if (selected) TextPrimary else TextMuted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
        Text(text = "$count", color = TextMuted, fontSize = 10.sp)
    }
}

@Composable
private fun BookmarkRow(
    bookmark: Bookmark,
    collections: List<BookmarkCollection>,
    showCollection: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    var showActions by remember { mutableStateOf(false) }
    val host = remember(bookmark.url) { BookmarkSerialization.bookmarkHost(bookmark.url) }
    val collectionId = BookmarkSerialization.resolveCollectionId(bookmark.collectionId)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(Color(BookmarkSerialization.collectionTone(collectionId))),
        )
        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = bookmark.title,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = host,
                color = TextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (bookmark.tags.isNotEmpty()) {
                Text(
                    text = bookmark.tags.joinToString(" ") { "#$it" },
                    color = AccentDim,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showCollection) {
                Text(
                    text = BookmarkSerialization.collectionNameById(collections, collectionId),
                    color = Color(BookmarkSerialization.collectionTone(collectionId)),
                    fontSize = 10.sp,
                )
            }
        }

        Box {
            IconButton(onClick = { showActions = true }, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = "Bookmark actions",
                    tint = TextMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            DropdownMenu(
                expanded = showActions,
                onDismissRequest = { showActions = false },
                containerColor = Elevated,
            ) {
                DropdownMenuItem(
                    text = { Text("Edit", color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        showActions = false
                        onEdit()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Copy link", color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        showActions = false
                        onCopy()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Move", color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        showActions = false
                        onMove()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Delete", color = Danger, fontSize = 13.sp) },
                    onClick = {
                        showActions = false
                        onDelete()
                    },
                )
            }
        }
    }
}

@Composable
private fun BookmarksEmptyState(filtered: Boolean, loading: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
            return@Column
        }
        Icon(
            Icons.Default.Bookmarks,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(42.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = if (filtered) "No bookmarks match that." else "No bookmarks yet.",
            color = TextMuted,
            fontSize = 14.sp,
        )
        if (!filtered) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "Tap the plus to save one.", color = TextMuted, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun BookmarkBanner(
    message: String,
    tone: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tone.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tone, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = message, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
internal fun bookmarkFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AccentDim,
    unfocusedBorderColor = Line,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = Accent,
    focusedContainerColor = Surface,
    unfocusedContainerColor = Surface,
)
