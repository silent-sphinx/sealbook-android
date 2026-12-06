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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.bookmarks.BookmarkBanner
import com.sealbook.app.ui.components.EmptyState
import com.sealbook.app.ui.components.FormSheet
import com.sealbook.app.ui.components.RotationOwedBanner
import com.sealbook.app.ui.components.SealbookMenuItem
import com.sealbook.app.ui.components.SealbookMoreAction
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SealbookTabBar
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.components.sealbookFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.DriveUiState
import com.sealbook.app.viewmodel.DriveViewModel
import com.sealbook.app.viewmodel.DriveViewModelFactory
import java.io.File
import java.text.DateFormat
import java.time.Instant
import java.util.Date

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
    onLock: () -> Unit,
    onSettings: () -> Unit,
    onTrash: (() -> Unit)? = null,
    onNavigateTab: (SealbookTab) -> Unit,
    viewModel: DriveViewModel = viewModel(factory = DriveViewModelFactory(session)),
) {
    val state by viewModel.uiState.collectAsState()
    val transfers by DriveTransfers.all.collectAsState()
    val context = LocalContext.current

    var showSearch by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Any?>(null) }
    var moving by remember { mutableStateOf<Any?>(null) }
    var deleting by remember { mutableStateOf<Any?>(null) }
    var risky by remember { mutableStateOf<DriveFile?>(null) }
    var saving by remember { mutableStateOf<DriveFile?>(null) }
    var viewing by remember { mutableStateOf<DriveFile?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            DriveTransfers.upload(context, session, viewModel.repository, uri, state.currentFolderId ?: DEFAULT_DRIVE_FOLDER_ID)
        }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val file = saving
        saving = null
        if (uri != null && file != null) {
            DriveTransfers.download(context, session, file) { copy ->
                context.contentResolver.openOutputStream(uri)?.use { out -> copy.inputStream().use { it.copyTo(out) } }
                copy.parentFile?.deleteRecursively()
                viewModel.clearMessages()
            }
        }
    }

    val openElsewhere = { file: DriveFile ->
        DriveTransfers.download(context, session, file) { opened -> view(context, opened, file) }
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
    BackHandler(enabled = state.currentFolderId != null && !showSearch) {
        viewModel.openFolder(DriveTree.parents(state.folders)[state.currentFolderId])
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(
                title = "Drive",
                busy = state.isLoading,
                session = session,
                actions = {
                    SealbookTopBarAction(
                        icon = Icons.Default.Search,
                        contentDescription = "Search files",
                        onClick = {
                            showSearch = !showSearch
                            if (!showSearch) viewModel.setSearchQuery("")
                        },
                    )
                    SealbookTopBarAction(
                        icon = if (state.grid) Icons.Default.ViewList else Icons.Default.GridView,
                        contentDescription = if (state.grid) "Show as a list" else "Show as a grid",
                        onClick = { viewModel.setGrid(!state.grid) },
                    )
                    DriveSortAction(state.sort, viewModel::setSort)
                    SealbookMoreAction(onSettings = onSettings, onTrash = onTrash, onRefresh = viewModel::loadVault, onLock = onLock)
                },
                content = {
                    if (showSearch) {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::setSearchQuery,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            placeholder = { Text("Search files", color = TextMuted, fontSize = FontSize.Body) },
                            singleLine = true,
                            colors = sealbookFieldColors(),
                            shape = Radius.Md,
                        )
                    }
                    Breadcrumb(state.path, onOpen = viewModel::openFolder)
                },
            )
        },
        bottomBar = {
            SealbookTabBar(
                current = SealbookTab.DRIVE,
                onSelect = { tab -> if (tab != SealbookTab.DRIVE) onNavigateTab(tab) },
            )
        },
        floatingActionButton = {
            Box {
                Box(
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .size(52.dp)
                        .clip(Radius.Lg)
                        .background(Accent)
                        .clickable { addMenu = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add to the drive", tint = Background, modifier = Modifier.size(26.dp))
                }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }, containerColor = Elevated) {
                    SealbookMenuItem("Upload files", icon = Icons.Default.UploadFile) {
                        addMenu = false
                        picker.launch(arrayOf("*/*"))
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
                    body = if (state.searchQuery.isBlank()) "Tap the plus to upload files or make a folder." else null,
                    loading = state.isLoading,
                )
            } else if (state.grid) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(128.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 92.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        HorizontalDivider(thickness = 1.dp, color = Line)
                    }
                    items(files, key = { it.id }) { file ->
                        FileRow(session, file,
                            onOpen = { if (DriveFileNames.isRisky(file.name)) risky = file else open(file) },
                            onSave = { saving = file; saver.launch(DriveFileNames.forDisk(file.name)) },
                            onRename = { renaming = file }, onMove = { moving = file }, onDelete = { deleting = file })
                        HorizontalDivider(thickness = 1.dp, color = Line)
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
                    "\"${DriveFileNames.forDisplay(name)}\"" + if (target is DriveFolder) " and everything in it" else "" +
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
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crumb("Drive", active = path.isEmpty()) { onOpen(null) }
        path.forEachIndexed { index, folder ->
            Text("/", color = TextMuted, fontSize = FontSize.Caption, modifier = Modifier.padding(horizontal = 4.dp))
            Crumb(DriveFileNames.forDisplay(folder.name), active = index == path.lastIndex) { onOpen(folder.id) }
        }
    }
}

@Composable
private fun Crumb(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (active) TextPrimary else Accent,
        fontSize = FontSize.Caption,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
        modifier = Modifier.clip(Radius.Sm).clickable(enabled = !active, onClick = onClick).padding(horizontal = 4.dp, vertical = 2.dp),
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
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Folder, contentDescription = null, tint = Accent, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                DriveFileNames.forDisplay(folder.name), color = TextPrimary, fontSize = FontSize.Body,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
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
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DriveThumb(session, file, Modifier.size(44.dp).clip(Radius.Sm))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    DriveFileNames.forDisplay(file.name), color = TextPrimary, fontSize = FontSize.Body,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(describe(file), color = TextMuted, fontSize = FontSize.Caption, maxLines = 1)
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
            modifier = Modifier.fillMaxWidth().clip(Radius.Md).background(Surface)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "Folder actions")
                .padding(12.dp),
        ) {
            Icon(Icons.Default.Folder, contentDescription = null, tint = Accent, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(6.dp))
            Text(DriveFileNames.forDisplay(folder.name), color = TextPrimary, fontSize = FontSize.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
            modifier = Modifier.fillMaxWidth().clip(Radius.Md).background(Surface)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "File actions"),
        ) {
            DriveThumb(session, file, Modifier.fillMaxWidth().height(96.dp), iconSize = 36)
            Text(
                DriveFileNames.forDisplay(file.name), color = TextPrimary, fontSize = FontSize.Caption,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        ItemMenu(menu, { menu = false }, onSave, onRename, onMove, onDelete)
    }
}

private fun describe(file: DriveFile): String {
    val changed = file.updatedAt?.let { runCatching { Date.from(Instant.parse(it)) }.getOrNull() }
        ?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(it) }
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
    Column(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 12.dp, vertical = 6.dp)) {
        transfers.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (t.upload) "Uploading " else "Downloading ") + DriveFileNames.forDisplay(t.name),
                        color = TextPrimary, fontSize = FontSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    when (t.state) {
                        TransferState.RUNNING -> LinearProgressIndicator(
                            progress = { t.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            color = Accent, trackColor = Line,
                        )
                        TransferState.FAILED -> Text(t.error ?: "Failed", color = Danger, fontSize = FontSize.Caption, maxLines = 2)
                        TransferState.DONE -> Text("Done", color = Success, fontSize = FontSize.Caption)
                    }
                }
                if (t.state == TransferState.FAILED) {
                    IconButton(onClick = { DriveTransfers.retry(t.id) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Try again", tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = {
                    if (t.state == TransferState.DONE) DriveTransfers.clearFinished() else DriveTransfers.cancel(t.id)
                }) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel", tint = TextMuted, modifier = Modifier.size(18.dp))
                }
            }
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
