package com.sealbook.app.ui.bookmarks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.bookmark.CollectionTree
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.components.RotationOwedBanner
import com.sealbook.app.ui.components.CappedFontScale
import com.sealbook.app.ui.components.PrimaryAction
import com.sealbook.app.ui.components.SbChip
import com.sealbook.app.ui.components.SearchField
import com.sealbook.app.ui.components.SealbookMenuItem
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.components.SectionLabel
import com.sealbook.app.ui.components.EmptyState
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.components.color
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
    viewModel: BookmarksViewModel = viewModel(factory = BookmarksViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    var showCollectionSheet by remember { mutableStateOf(false) }
    val counts = remember(uiState.bookmarks) {
        uiState.bookmarks.groupingBy { BookmarkSerialization.resolveCollectionId(it.collectionId) }.eachCount()
    }
    var toDelete by remember { mutableStateOf<Bookmark?>(null) }
    var moveTarget by remember { mutableStateOf<Bookmark?>(null) }

    val selectedCollection = uiState.collections.firstOrNull { it.id == uiState.selectedCollectionId }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            SealbookTopBar(
                title = selectedCollection?.name ?: "All bookmarks",
                busy = uiState.isLoading,
                onTitleClick = { showCollectionSheet = true },
                titleCount = selectedCollection?.let { counts[it.id] ?: 0 } ?: uiState.liveBookmarks.size,
                actions = {
                    BookmarkSortAction(current = uiState.sort, onSelect = viewModel::setSort)
                },
            ) {
                CappedFontScale {
                    SearchField(
                        query = uiState.searchQuery,
                        onQueryChange = viewModel::setSearchQuery,
                        placeholder = "Search bookmarks",
                        modifier = Modifier.padding(start = Space.Lg, end = Space.Lg, top = Space.Xs, bottom = 10.dp),
                    )
                    val tags = remember(uiState.bookmarks, uiState.collections) { uiState.tags }
                    if (tags.isNotEmpty()) {
                        TagFilterRow(
                            tags = tags,
                            selected = uiState.selectedTag,
                            onSelect = viewModel::selectTag,
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            PrimaryAction(text = "New bookmark", icon = Icons.Default.Add, onClick = { viewModel.newBookmark() })
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            RotationOwedBanner(session)
            uiState.errorMessage?.let { message ->
                BookmarkBanner(message = message, tone = Tone.Error) {
                    viewModel.clearMessages()
                }
            }
            uiState.warningMessage?.let { message ->
                BookmarkBanner(message = message, tone = Tone.Warning) {
                    viewModel.clearMessages()
                }
            }
            uiState.successMessage?.let { message ->
                BookmarkBanner(message = message, tone = Tone.Success) {
                    viewModel.clearMessages()
                }
            }

            val rows = remember(
                uiState.bookmarks,
                uiState.searchQuery,
                uiState.selectedCollectionId,
                uiState.selectedTag,
                uiState.collections,
                uiState.sort,
            ) { uiState.visibleBookmarks }

            // Hidden during a search, as on web: the grid is not filtered by it.
            val topCollections = remember(uiState.collections, uiState.selectedCollectionId, uiState.searchQuery) {
                if (uiState.selectedCollectionId == ALL_COLLECTIONS && uiState.searchQuery.isBlank()) {
                    CollectionTree.build(uiState.collections).map { it.collection }
                        .filter { it.id !in uiState.archivedCollectionIds }
                } else {
                    emptyList()
                }
            }
            if (rows.isEmpty() && topCollections.isEmpty()) {
                BookmarksEmptyState(
                    filtered = uiState.searchQuery.isNotBlank() || uiState.selectedTag != null,
                    loading = uiState.isLoading,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 92.dp),
                ) {
                    if (topCollections.isNotEmpty()) {
                        item { SectionLabel("Collections", Modifier.padding(start = Space.Lg, top = 12.dp, bottom = 8.dp)) }
                        items(topCollections.chunked(2)) { pair ->
                            Row(
                                modifier = Modifier.padding(horizontal = Space.Lg).padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { collection ->
                                    CollectionCard(
                                        name = collection.name,
                                        tone = Color(BookmarkSerialization.collectionTone(uiState.collections, collection.id)),
                                        count = counts[collection.id] ?: 0,
                                        onClick = { viewModel.selectCollection(collection.id) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                        item { SectionLabel("Bookmarks", Modifier.padding(start = Space.Lg, top = 8.dp, bottom = 2.dp)) }
                        if (rows.isEmpty()) {
                            item {
                                Text(
                                    text = if (uiState.selectedTag != null) "No bookmarks match that." else "No bookmarks yet. Tap New bookmark to save one.",
                                    color = TextMuted,
                                    fontSize = FontSize.Body,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                )
                            }
                        }
                    }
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
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = SealbookTheme.colors.dividerSoft,
                            modifier = Modifier.padding(horizontal = Space.Lg),
                        )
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
        BookmarkCollectionSheet(
            collections = uiState.collections,
            bookmarks = uiState.bookmarks,
            selectedId = uiState.selectedCollectionId,
            onSelect = viewModel::selectCollection,
            onDismiss = { showCollectionSheet = false },
            onCreate = viewModel::createCollection,
            onRename = viewModel::renameCollection,
            onColor = viewModel::setCollectionColor,
            onHideFromAll = viewModel::setCollectionHideFromAll,
            onArchive = viewModel::setCollectionArchived,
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
private fun TagFilterRow(tags: List<String>, selected: String?, onSelect: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Space.Lg),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(bottom = Space.Sm),
    ) {
        items(tags, key = { it }) { tag ->
            SbChip(text = "#$tag", selected = tag.equals(selected, ignoreCase = true), onClick = { onSelect(tag) })
        }
    }
}

@Composable
private fun CollectionCard(name: String, tone: Color, count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(Radius.Md)
            .background(SealbookTheme.colors.panelTint)
            .border(1.dp, SealbookTheme.colors.divider, Radius.Md)
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(tone))
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = name,
            color = TextPrimary,
            fontSize = FontSize.Small,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (count > 0) Text("$count", color = TextMuted, fontSize = FontSize.Caption)
    }
}

@OptIn(ExperimentalFoundationApi::class)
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

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onOpen,
                    onLongClick = { showActions = true },
                    onLongClickLabel = "Bookmark actions",
                )
                .heightIn(min = 60.dp)
                .padding(start = Space.Lg + 4.dp, end = Space.Lg + 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tone = Color(BookmarkSerialization.collectionTone(collections, collectionId))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(Radius.Sm)
                    .background(tone.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = host.firstOrNull()?.uppercase() ?: "#",
                    color = toneOnSurface(tone, SealbookTheme.colors.isDark),
                    fontSize = FontSize.Small,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bookmark.title,
                    color = TextPrimary,
                    fontSize = FontSize.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val details = buildList {
                    add(host)
                    if (showCollection) add(BookmarkSerialization.collectionNameById(collections, collectionId))
                    if (bookmark.tags.isNotEmpty()) add(bookmark.tags.joinToString(" ") { "#$it" })
                }
                Text(
                    text = details.joinToString(" · "),
                    color = TextMuted,
                    fontSize = FontSize.Caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        DropdownMenu(
            expanded = showActions,
            onDismissRequest = { showActions = false },
            containerColor = Elevated,
        ) {
            DropdownMenuItem(
                text = { Text("Edit", color = TextPrimary, fontSize = FontSize.Body) },
                onClick = {
                    showActions = false
                    onEdit()
                },
            )
            DropdownMenuItem(
                text = { Text("Copy link", color = TextPrimary, fontSize = FontSize.Body) },
                onClick = {
                    showActions = false
                    onCopy()
                },
            )
            DropdownMenuItem(
                text = { Text("Move", color = TextPrimary, fontSize = FontSize.Body) },
                onClick = {
                    showActions = false
                    onMove()
                },
            )
            DropdownMenuItem(
                text = { Text("Delete", color = Danger, fontSize = FontSize.Body) },
                onClick = {
                    showActions = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun BookmarksEmptyState(filtered: Boolean, loading: Boolean) {
    EmptyState(
        icon = Icons.Default.Bookmarks,
        title = if (filtered) "No bookmarks match that." else "No bookmarks yet.",
        body = if (!filtered) "Tap New bookmark to save one." else null,
        loading = loading,
    )
}

@Composable
internal fun BookmarkBanner(
    message: String,
    tone: Tone,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tone.color.copy(alpha = 0.12f))
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tone.icon, contentDescription = null, tint = tone.color, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = message, color = TextPrimary, fontSize = FontSize.Caption, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
    }
}

/** The header's sort button, with the current order ticked in its menu. */
@Composable
private fun BookmarkSortAction(current: BookmarkSort, onSelect: (BookmarkSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SealbookTopBarAction(
            icon = Icons.AutoMirrored.Filled.Sort,
            contentDescription = "Sort bookmarks: ${current.label}",
            onClick = { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Elevated) {
            BookmarkSort.entries.forEach { sort ->
                SealbookMenuItem(sort.label, checked = sort == current) {
                    open = false
                    onSelect(sort)
                }
            }
        }
    }
}
