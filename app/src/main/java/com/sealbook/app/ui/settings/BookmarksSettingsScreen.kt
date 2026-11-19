package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.bookmark.CollectionTree
import com.sealbook.app.data.model.DEFAULT_BOOKMARK_COLLECTION_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.calendar.CalendarProgressDialog
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.BookmarksViewModel
import com.sealbook.app.viewmodel.BookmarksViewModelFactory

private const val NEW_COLLECTION = "new"

/** The web client's Bookmarks settings: a JSON export by source collection, and an import into one. */
@Composable
fun BookmarksSettingsScreen(
    session: Session,
    onBack: () -> Unit,
    viewModel: BookmarksViewModel = viewModel(factory = BookmarksViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    var exportId by remember { mutableStateOf<String?>(null) }
    var importId by remember { mutableStateOf(DEFAULT_BOOKMARK_COLLECTION_ID) }
    var newName by remember { mutableStateOf("") }
    val rows = uiState.rows
    val counts = remember(uiState.bookmarks) {
        uiState.bookmarks.groupingBy { BookmarkSerialization.resolveCollectionId(it.collectionId) }.eachCount()
    }

    LaunchedEffect(uiState.collections) {
        if (importId != NEW_COLLECTION && uiState.collections.none { it.id == importId }) {
            importId = uiState.collections.firstOrNull()?.id ?: NEW_COLLECTION
        }
    }

    val exportCount = if (exportId == null) uiState.bookmarks.size else counts[exportId] ?: 0
    val canImport = uiState.importProgress == null && uiState.pendingImport == null && (importId != NEW_COLLECTION || newName.isNotBlank())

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
                Text("Bookmarks", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            uiState.errorMessage?.let {
                VaultSettingsNotice(message = it, tone = Danger, onDismiss = viewModel::clearMessages)
            }
            uiState.successMessage?.let {
                VaultSettingsNotice(message = it, tone = Success, onDismiss = viewModel::clearMessages)
            }

            ImportCard(
                noun = "bookmarks",
                sources = "your browser's bookmarks file (.html), a Sealbook bookmark export or any JSON list of links (.json)",
                mimeTypes = arrayOf("text/html", "application/json", "*/*"),
                enabled = canImport,
                onFile = { uri ->
                    val content = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    if (content == null) {
                        "The file could not be opened."
                    } else {
                        val creating = importId == NEW_COLLECTION
                        viewModel.importBookmarks(
                            content = content,
                            collectionId = if (creating) DEFAULT_BOOKMARK_COLLECTION_ID else importId,
                            newCollectionName = newName.takeIf { creating },
                        )
                        if (creating) newName = ""
                        null
                    }
                },
                targets = {
                    CollectionPicker(
                        label = "Import into",
                        rows = rows,
                        counts = null,
                        allOption = null,
                        newOption = "New collection",
                        selected = importId,
                        onSelect = { importId = it ?: NEW_COLLECTION },
                    )
                    if (importId == NEW_COLLECTION) {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            label = { Text("Collection name", fontSize = 12.sp) },
                            placeholder = { Text("e.g. Imported, Work, Reading list", fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = formTextFieldColors(),
                            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                review = {
                    uiState.pendingImport?.let { pending ->
                        BookmarkImportReview(
                            pending = pending,
                            collections = uiState.collections,
                            onOptions = viewModel::setImportOptions,
                            onCancel = viewModel::cancelImport,
                            onImport = viewModel::confirmImport,
                        )
                    }
                },
            )

            ExportCard(
                noun = "bookmarks",
                available = exportCount,
                onExport = {
                    val data = viewModel.exportBookmarks(exportId)
                    ExportFile(data.filename, "application/json", data.data)
                },
                choices = {
                    CollectionPicker(
                        label = "Export from",
                        rows = rows,
                        counts = counts,
                        allOption = "All collections (${uiState.bookmarks.size})",
                        newOption = null,
                        selected = exportId,
                        onSelect = { exportId = it },
                    )
                    SettingsDropdown(
                        label = "Format",
                        options = listOf(DropdownOption(Unit, "Sealbook JSON (.json)")),
                        selected = Unit,
                        onSelect = {},
                    )
                },
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    uiState.importProgress?.let { progress ->
        CalendarProgressDialog(
            title = "Importing bookmarks",
            description = "Each bookmark is encrypted and uploaded separately. Keep the app open.",
            current = progress.current,
            total = progress.total,
        )
    }
}

/** [selected] is a collection id, null for [allOption], or [NEW_COLLECTION] for [newOption]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionPicker(
    label: String,
    rows: List<CollectionTree.Node>,
    counts: Map<String, Int>?,
    allOption: String?,
    newOption: String?,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    fun nameOf(node: CollectionTree.Node): String =
        node.collection.name + (counts?.let { " (${it[node.collection.id] ?: 0})" } ?: "")
    val current = when (selected) {
        null -> allOption
        NEW_COLLECTION -> newOption
        else -> rows.firstOrNull { it.collection.id == selected }?.let(::nameOf)
    } ?: "Select a collection"
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = current,
            onValueChange = {},
            readOnly = true,
            label = { Text(label, fontSize = 12.sp) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = formTextFieldColors(),
            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            fun pick(id: String?) {
                onSelect(id)
                open = false
            }
            allOption?.let { DropdownMenuItem(text = { Text(it, color = TextPrimary) }, onClick = { pick(null) }) }
            rows.forEach { node ->
                DropdownMenuItem(
                    text = { Text("${"  ".repeat(node.depth)}${nameOf(node)}", color = TextPrimary) },
                    onClick = { pick(node.collection.id) },
                )
            }
            newOption?.let {
                DropdownMenuItem(text = { Text("$it…", color = Accent) }, onClick = { pick(NEW_COLLECTION) })
            }
        }
    }
}
