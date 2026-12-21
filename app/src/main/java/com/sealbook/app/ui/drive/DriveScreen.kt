package com.sealbook.app.ui.drive

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.drive.DriveFileNames
import com.sealbook.app.data.drive.DriveTransfer
import com.sealbook.app.data.drive.DrivePreview
import com.sealbook.app.data.drive.DriveTransfers
import com.sealbook.app.data.drive.PreviewKind
import com.sealbook.app.data.drive.DriveTree
import com.sealbook.app.data.drive.TransferState
import com.sealbook.app.data.drive.TransferSummary
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.bookmarks.BookmarkBanner
import com.sealbook.app.ui.components.EmptyState
import com.sealbook.app.ui.components.CappedFontScale
import com.sealbook.app.ui.components.ConfirmDialog
import com.sealbook.app.ui.components.PrimaryAction
import com.sealbook.app.ui.components.SearchField
import com.sealbook.app.ui.components.FormSheet
import com.sealbook.app.ui.components.RotationOwedBanner
import com.sealbook.app.ui.components.SealbookMenuItem
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.components.sealbookFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.DriveUiState
import com.sealbook.app.viewmodel.DriveViewModel
import com.sealbook.app.viewmodel.DriveViewModelFactory
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.OnFilesPicked
import com.sealbook.app.ui.components.PickSlot

/**
 * The drive: folders and files, as a list or a grid of previews.
 *
 * Pictures and text open in the app. Every other type opens in another app,
 * since that is the one thing every file type has in common: it is fetched
 * whole into a private cache folder first, checked against its hash, and
 * wiped on lock.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveScreen(
    session: Session,
    viewModel: DriveViewModel = viewModel(factory = DriveViewModelFactory(session)),
) {
    val state by viewModel.uiState.collectAsState()
    val transfers by DriveTransfers.all.collectAsState()
    val context = LocalContext.current

    var newFolder by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Any?>(null) }
    var moving by remember { mutableStateOf<Any?>(null) }
    var deleting by remember { mutableStateOf<Any?>(null) }
    var risky by remember { mutableStateOf<DriveFile?>(null) }
    var saving by remember { mutableStateOf<DriveFile?>(null) }
    var viewing by remember { mutableStateOf<DriveFile?>(null) }

    val picks = LocalFilePicks.current
    OnFilesPicked(PickSlot.DRIVE_UPLOAD) { uris, (folderId) ->
        uris.forEach { DriveTransfers.upload(context, session, viewModel.repository, it, folderId) }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val file = saving
        saving = null
        if (uri != null && file != null) {
            DriveTransfers.download(context, session, file) { copy ->
                try {
                    val out = context.contentResolver.openOutputStream(uri)
                        ?: error("The place you chose cannot be written to.")
                    out.use { sink -> copy.inputStream().use { it.copyTo(sink) } }
                } finally {
                    copy.parentFile?.deleteRecursively()
                }
            }
        }
    }

    val openElsewhere = { file: DriveFile ->
        DriveTransfers.download(context, session, file, opens = true) { opened ->
            withContext(Dispatchers.Main) { view(context, opened, file) }
        }
        Unit
    }
    // Pictures and text open in the app; anything else, and anything that can run, goes to another app.
    val open = { file: DriveFile ->
        if (DriveFileNames.isRisky(file.name) || DrivePreview.kindOf(file.name, file.size) == PreviewKind.EXTERNAL) {
            openElsewhere(file)
        } else {
            viewing = file
        }
        Unit
    }

    // Back climbs the folders before it leaves the screen.
    BackHandler(enabled = state.currentFolderId != null) {
        viewModel.openFolder(DriveTree.parents(state.folders)[state.currentFolderId])
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            SealbookTopBar(
                title = state.path.lastOrNull()?.let { DriveFileNames.forDisplay(it.name) } ?: "Drive",
                busy = state.isLoading,
                onBack = if (state.currentFolderId != null) {
                    { viewModel.openFolder(DriveTree.parents(state.folders)[state.currentFolderId]) }
                } else {
                    null
                },
                actions = {
                    SealbookTopBarAction(
                        icon = if (state.grid) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                        contentDescription = if (state.grid) "Show as a list" else "Show as a grid",
                        onClick = { viewModel.setGrid(!state.grid) },
                    )
                    DriveSortAction(state.sort, viewModel::setSort)
                },
            ) {
                CappedFontScale {
                    SearchField(
                        query = state.searchQuery,
                        onQueryChange = viewModel::setSearchQuery,
                        placeholder = "Search files",
                        modifier = Modifier.padding(start = Space.Lg, end = Space.Lg, top = Space.Xs, bottom = if (state.path.isEmpty()) 10.dp else 4.dp),
                    )
                    if (state.path.isNotEmpty()) Breadcrumb(state.path, onOpen = viewModel::openFolder)
                }
            }
        },
        floatingActionButton = {
            Box {
                PrimaryAction(text = "Add", icon = Icons.Default.Add, onClick = { addMenu = true })
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }, containerColor = Elevated) {
                    SealbookMenuItem("Upload files", icon = Icons.Default.UploadFile) {
                        addMenu = false
                        val folderId = state.currentFolderId ?: DEFAULT_DRIVE_FOLDER_ID
                        picks.pick(PickSlot.DRIVE_UPLOAD, listOf(folderId)) { documents.launch(arrayOf("*/*")) }
                    }
                    SealbookMenuItem("New folder", icon = Icons.Default.CreateNewFolder) {
                        addMenu = false
                        newFolder = true
                    }
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            RotationOwedBanner(session)
            state.errorMessage?.let { BookmarkBanner(it, Danger, Icons.Default.ErrorOutline, viewModel::clearMessages) }
            state.successMessage?.let { BookmarkBanner(it, Success, Icons.Default.CheckCircle, viewModel::clearMessages) }
            TransferList(transfers)

            val folders = state.subfolders
            val files = state.visibleFiles
            if (folders.isEmpty() && files.isEmpty()) {
                EmptyState(
                    icon = Icons.Default.Folder,
                    title = if (state.searchQuery.isNotBlank()) "Nothing matches that." else "This folder is empty.",
                    body = if (state.searchQuery.isBlank()) "Tap Add to upload files or make a folder." else null,
                    loading = state.isLoading,
                )
            } else if (state.grid) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(128.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 92.dp),
                ) {
                    items(folders, key = { it.id }, span = { GridItemSpan(1) }) { folder ->
                        FolderTile(folder, onOpen = { viewModel.openFolder(folder.id) },
                            onRename = { renaming = folder }, onMove = { moving = folder }, onDelete = { deleting = folder })
                    }
                    items(files, key = { it.id }) { file ->
                        FileTile(session, file,
                            onOpen = { if (DriveFileNames.isRisky(file.name)) risky = file else open(file) },
                            onSave = { saving = file; saver.launch(DriveFileNames.forDisk(file.name)) },
                            onRename = { renaming = file }, onMove = { moving = file }, onDelete = { deleting = file })
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 92.dp)) {
                    items(folders, key = { it.id }) { folder ->
                        FolderRow(folder, onOpen = { viewModel.openFolder(folder.id) },
                            onRename = { renaming = folder }, onMove = { moving = folder }, onDelete = { deleting = folder })
                        HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.dividerSoft, modifier = Modifier.padding(horizontal = Space.Lg))
                    }
                    items(files, key = { it.id }) { file ->
                        FileRow(session, file,
                            onOpen = { if (DriveFileNames.isRisky(file.name)) risky = file else open(file) },
                            onSave = { saving = file; saver.launch(DriveFileNames.forDisk(file.name)) },
                            onRename = { renaming = file }, onMove = { moving = file }, onDelete = { deleting = file })
                        HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.dividerSoft, modifier = Modifier.padding(horizontal = Space.Lg))
                    }
                }
            }
        }
    }

    if (newFolder) {
        NameSheet("New folder", "Create", "", onDismiss = { newFolder = false }) {
            viewModel.createFolder(it)
            newFolder = false
        }
    }
    renaming?.let { target ->
        val current = (target as? DriveFolder)?.name ?: (target as DriveFile).name
        NameSheet("Rename", "Rename", current, onDismiss = { renaming = null }) { name ->
            if (target is DriveFolder) viewModel.renameFolder(target, name) else viewModel.renameFile(target as DriveFile, name)
            renaming = null
        }
    }
    moving?.let { target ->
        MoveDialog(
            folders = state.folders,
            excluded = (target as? DriveFolder)?.let { DriveTree.subtree(state.folders, it.id).toSet() } ?: emptySet(),
            onPick = { destination ->
                if (target is DriveFolder) viewModel.moveFolder(target, destination) else viewModel.moveFile(target as DriveFile, destination)
                moving = null
            },
            onDismiss = { moving = null },
        )
    }
    deleting?.let { target ->
        val name = (target as? DriveFolder)?.name ?: (target as DriveFile).name
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Elevated,
            title = { Text("Move to the trash?", color = TextPrimary, fontSize = FontSize.Title) },
            text = {
                Text(
                    "\"${DriveFileNames.forDisplay(name)}\"" + (if (target is DriveFolder) " and everything in it" else "") +
                        " can be restored from the trash.",
                    color = TextMuted, fontSize = FontSize.Body,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (target is DriveFolder) viewModel.trashFolder(target) else viewModel.trashFile(target as DriveFile)
                    deleting = null
                }) { Text("Move to trash", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel", color = TextMuted) } },
        )
    }
    viewing?.let { file ->
        DriveViewer(
            session = session,
            file = file,
            kind = DrivePreview.kindOf(file.name, file.size),
            onSave = {
                saving = file
                saver.launch(DriveFileNames.forDisk(file.name))
            },
            onOpenElsewhere = { openElsewhere(file) },
            onDismiss = { viewing = null },
        )
    }
    risky?.let { file ->
        AlertDialog(
            onDismissRequest = { risky = null },
            containerColor = Elevated,
            title = { Text("Open a program?", color = TextPrimary, fontSize = FontSize.Title) },
            text = {
                Text(
                    "\"${DriveFileNames.forDisplay(file.name)}\" can run code on this device. Only open it if you know where it came from.",
                    color = TextMuted, fontSize = FontSize.Body,
                )
            },
            confirmButton = { TextButton(onClick = { openElsewhere(file); risky = null }) { Text("Open anyway", color = Danger) } },
            dismissButton = { TextButton(onClick = { risky = null }) { Text("Cancel", color = TextMuted) } },
        )
    }
}

private fun view(context: Context, file: File, entry: DriveFile) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.driveprovider", file)
    val extension = MimeTypeMap.getFileExtensionFromUrl(file.name)
    // The stored type was set by whichever device uploaded it, so the extension decides first.
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase())
        ?: entry.mimeType.ifBlank { "application/octet-stream" }
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        file.parentFile?.deleteRecursively()
    }
}

@Composable
private fun Breadcrumb(path: List<DriveFolder>, onOpen: (String?) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = Space.Md, end = Space.Md, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crumb("Drive", active = path.isEmpty()) { onOpen(null) }
        path.forEachIndexed { index, folder ->
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Faint, modifier = Modifier.size(14.dp))
            Crumb(DriveFileNames.forDisplay(folder.name), active = index == path.lastIndex) { onOpen(folder.id) }
        }
    }
}

@Composable
private fun Crumb(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (active) TextPrimary else TextMuted,
        fontSize = FontSize.Caption,
        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        maxLines = 1,
        modifier = Modifier.clip(Radius.Sm).clickable(enabled = !active, onClick = onClick).padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
private fun DriveSortAction(current: DriveSort, onSelect: (DriveSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SealbookTopBarAction(Icons.AutoMirrored.Filled.Sort, "Sort files: ${current.label}") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Elevated) {
            DriveSort.entries.forEach { sort ->
                SealbookMenuItem(sort.label, checked = sort == current) {
                    open = false
                    onSelect(sort)
                }
            }
        }
    }
}

@Composable
private fun ItemMenu(
    open: Boolean,
    onDismiss: () -> Unit,
    onSave: (() -> Unit)?,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss, containerColor = Elevated) {
        if (onSave != null) SealbookMenuItem("Save to device") { onDismiss(); onSave() }
        SealbookMenuItem("Rename") { onDismiss(); onRename() }
        SealbookMenuItem("Move to") { onDismiss(); onMove() }
        DropdownMenuItem(
            text = { Text("Move to trash", color = Danger, fontSize = FontSize.Body) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderRow(folder: DriveFolder, onOpen: () -> Unit, onRename: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier.fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "Folder actions")
                .heightIn(min = 56.dp)
                .padding(horizontal = Space.Lg + 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Folder, contentDescription = null, tint = Accent, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text(
                DriveFileNames.forDisplay(folder.name), color = TextPrimary, fontSize = FontSize.Body,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ItemMenu(menu, { menu = false }, null, onRename, onMove, onDelete)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    session: Session, file: DriveFile, onOpen: () -> Unit, onSave: () -> Unit,
    onRename: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier.fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "File actions")
                .heightIn(min = 56.dp)
                .padding(horizontal = Space.Lg + 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DriveThumb(session, file, Modifier.size(40.dp).clip(Radius.Sm), iconSize = 22)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    DriveFileNames.forDisplay(file.name), color = TextPrimary, fontSize = FontSize.Body,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(describe(file), color = TextMuted, fontSize = FontSize.Caption, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
        }
        ItemMenu(menu, { menu = false }, onSave, onRename, onMove, onDelete)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTile(folder: DriveFolder, onOpen: () -> Unit, onRename: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(
            modifier = Modifier.fillMaxWidth().clip(Radius.Md)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "Folder actions")
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.fillMaxWidth().height(TILE_IMAGE_HEIGHT).clip(Radius.Md).background(SealbookTheme.colors.hover),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Folder, contentDescription = null, tint = Accent, modifier = Modifier.size(36.dp))
            }
            TileName(DriveFileNames.forDisplay(folder.name))
        }
        ItemMenu(menu, { menu = false }, null, onRename, onMove, onDelete)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileTile(
    session: Session, file: DriveFile, onOpen: () -> Unit, onSave: () -> Unit,
    onRename: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(
            modifier = Modifier.fillMaxWidth().clip(Radius.Md)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "File actions")
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DriveThumb(session, file, Modifier.fillMaxWidth().height(TILE_IMAGE_HEIGHT).clip(Radius.Md), iconSize = 36)
            TileName(DriveFileNames.forDisplay(file.name))
        }
        ItemMenu(menu, { menu = false }, onSave, onRename, onMove, onDelete)
    }
}

private val TILE_IMAGE_HEIGHT = 96.dp

@Composable
private fun TileName(name: String) {
    Text(
        name, color = TextPrimary, fontSize = FontSize.Caption, textAlign = TextAlign.Center,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
}

private fun describe(file: DriveFile): String {
    val changed = file.changedAt?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date.from(it)) }
    return listOfNotNull(formatSize(file.size), changed).joinToString(" · ")
}

internal fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1048576.0)
    else -> "%.2f GB".format(bytes / 1073741824.0)
}

@Composable
private fun TransferList(transfers: List<DriveTransfer>) {
    if (transfers.isEmpty()) return
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(SealbookTheme.colors.panelTint).padding(start = Space.Lg, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
        if (transfers.size > 1) {
            val summary = TransferSummary.of(transfers)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    summary.text, color = TextMuted, fontSize = FontSize.Caption,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (summary.canRetryAll) {
                    TextButton(onClick = DriveTransfers::retryAll) { Text("Retry all", color = Accent, fontSize = FontSize.Caption) }
                }
                TextButton(onClick = { if (summary.dropsUploads) asking = true else DriveTransfers.cancelAll() }) {
                    Text(if (summary.active) "Cancel all" else "Clear all", color = TextMuted, fontSize = FontSize.Caption)
                }
            }
        }
        // Many files picked at once must not push the folder off the screen.
        LazyColumn(Modifier.heightIn(max = TRANSFERS_HEIGHT)) {
            items(transfers, key = { it.id }) { TransferRow(it) }
        }
    }
    if (asking) {
        ConfirmDialog(
            heading = "Cancel all uploads?",
            body = "Everything waiting, running or failed is removed from the list. " +
                "Files on this device and files already uploaded are kept.",
            confirmLabel = "Cancel all",
            tone = Tone.Danger,
            dismissLabel = "Keep",
            onConfirm = {
                asking = false
                DriveTransfers.cancelAll()
            },
            onDismiss = { asking = false },
        )
    }
}

private val TRANSFERS_HEIGHT = 200.dp

@Composable
private fun TransferRow(t: DriveTransfer) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            val verb = when {
                t.state == TransferState.DONE -> if (t.upload) "Uploaded " else "Saved "
                t.state == TransferState.SKIPPED -> "Skipped "
                t.state == TransferState.QUEUED -> ""
                else -> if (t.upload) "Uploading " else "Downloading "
            }
            Text(
                verb + DriveFileNames.forDisplay(t.name),
                color = TextPrimary, fontSize = FontSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            when (t.state) {
                TransferState.RUNNING -> LinearProgressIndicator(
                    progress = { t.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    color = Accent, trackColor = SealbookTheme.colors.divider,
                )
                TransferState.QUEUED -> Text("Waiting", color = TextMuted, fontSize = FontSize.Caption)
                TransferState.FAILED -> Text(t.error ?: "Failed", color = Danger, fontSize = FontSize.Caption, maxLines = 2)
                TransferState.DONE -> t.storedAs?.let {
                    Text(
                        "The name was taken, so it is now “${DriveFileNames.forDisplay(it)}”",
                        color = TextMuted, fontSize = FontSize.Caption, maxLines = 2,
                    )
                }
                TransferState.SKIPPED -> Text("Already in this folder", color = TextMuted, fontSize = FontSize.Caption)
            }
        }
        if (t.failed && t.canRetry) {
            IconButton(onClick = { DriveTransfers.retry(t.id) }) {
                Icon(Icons.Default.Refresh, contentDescription = "Try again", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
        IconButton(onClick = { DriveTransfers.cancel(t.id) }) {
            val label = if (t.finished || t.failed) "Dismiss" else "Cancel"
            Icon(Icons.Default.Close, contentDescription = label, tint = TextMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun NameSheet(title: String, confirm: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    FormSheet(
        title = title,
        confirmLabel = confirm,
        onConfirm = { onConfirm(text) },
        onDismiss = onDismiss,
        confirmEnabled = text.isNotBlank(),
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Name", color = TextMuted, fontSize = FontSize.Caption) },
            singleLine = true,
            colors = sealbookFieldColors(),
            shape = Radius.Md,
        )
    }
}

/** The folders as an indented list, with the top of the drive first. */
@Composable
private fun MoveDialog(
    folders: List<DriveFolder>,
    excluded: Set<String>,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val rows = remember(folders) { flatten(folders) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Elevated,
        title = { Text("Move to", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            LazyColumn {
                item { MoveRow("Drive", 0) { onPick(null) } }
                items(rows.filter { it.first.id !in excluded }, key = { it.first.id }) { (folder, depth) ->
                    MoveRow(DriveFileNames.forDisplay(folder.name), depth + 1) { onPick(folder.id) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

@Composable
private fun MoveRow(label: String, depth: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = (depth * 16).dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Folder, contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = TextPrimary, fontSize = FontSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun flatten(folders: List<DriveFolder>): List<Pair<DriveFolder, Int>> {
    val out = mutableListOf<Pair<DriveFolder, Int>>()
    fun walk(parent: String?, depth: Int) {
        for (folder in DriveTree.foldersIn(folders, parent)) {
            out += folder to depth
            walk(folder.id, depth + 1)
        }
    }
    walk(null, 0)
    return out
}
