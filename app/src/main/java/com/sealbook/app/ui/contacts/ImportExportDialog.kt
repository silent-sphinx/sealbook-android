package com.sealbook.app.ui.contacts

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.importer.ExportResult
import com.sealbook.app.data.importer.ImportExportManager
import com.sealbook.app.data.importer.ImportResult
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.ImportProgress

fun getFileNameFromUri(context: Context, uri: Uri): String {
    var name = "import_file"
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (nameIdx != -1 && cursor.moveToFirst()) {
            name = cursor.getString(nameIdx)
        }
    }
    return name
}

fun getFileSizeFromUri(context: Context, uri: Uri): Long? {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (sizeIdx != -1 && cursor.moveToFirst() && !cursor.isNull(sizeIdx)) {
            return cursor.getLong(sizeIdx)
        }
    }
    return null
}

@Composable
fun ImportExportDialog(
    addressBooks: List<AddressBook>,
    selectedBookId: String,
    isLoading: Boolean,
    importProgress: ImportProgress? = null,
    onDismiss: () -> Unit,
    onImport: (contacts: List<ContactDraft>, targetBookId: String) -> Unit,
    onExport: (format: String, targetBookId: String?) -> ExportResult
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(0) } // 0 = Import, 1 = Export

    // Import state
    var targetImportBookId by remember { mutableStateOf(if (selectedBookId == "all") DEFAULT_ADDRESS_BOOK_ID else selectedBookId) }
    var importResult by remember { mutableStateOf<ImportResult?>(null) }
    var importFileName by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }

    // Export state
    var exportFormat by remember { mutableStateOf("vcf") }
    var exportTargetBookId by remember { mutableStateOf(selectedBookId) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                importError = null
                val fileName = getFileNameFromUri(context, uri)
                val fileSize = getFileSizeFromUri(context, uri)
                if (fileSize != null && fileSize > ImportExportManager.MAX_IMPORT_BYTES) {
                    importError = "Import files must be 5 MB or smaller."
                    importResult = null
                    return@rememberLauncherForActivityResult
                }
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val res = ImportExportManager.parseImportContent(fileName, text, targetImportBookId)
                if (res.contacts.isEmpty()) {
                    importError = "No valid contacts found in $fileName"
                    importResult = null
                } else {
                    importFileName = fileName
                    importResult = res
                }
            } catch (t: Throwable) {
                importError = "Failed to read file: ${t.message}"
                importResult = null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        containerColor = Panel,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
        title = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.SwapVert, contentDescription = null, tint = Accent, modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Import & Export", color = TextPrimary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleLarge)
                }
                Spacer(modifier = Modifier.height(12.dp))
                SecondaryTabRow(
                    selectedTabIndex = activeTab,
                    containerColor = Surface,
                    contentColor = Accent
                ) {
                    Tab(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        text = { Text("Import", fontWeight = FontWeight.Medium) }
                    )
                    Tab(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        text = { Text("Export", fontWeight = FontWeight.Medium) }
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (activeTab == 0) {
                    // --- IMPORT VIEW ---
                    Text(
                        "Import contacts from vCard (.vcf), CSV (.csv), or JSON (.json) files into your encrypted vault.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text("Destination Address Book", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Spacer(modifier = Modifier.height(6.dp))

                    var showBookMenu by remember { mutableStateOf(false) }
                    val currentBookName = addressBooks.find { it.id == targetImportBookId }?.name ?: DEFAULT_ADDRESS_BOOK_NAME
                    Box {
                        OutlinedCard(
                            onClick = { showBookMenu = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.outlinedCardColors(containerColor = Background),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(currentBookName, color = TextPrimary, fontSize = 14.sp)
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextMuted)
                            }
                        }
                        DropdownMenu(
                            expanded = showBookMenu,
                            onDismissRequest = { showBookMenu = false },
                            modifier = Modifier.background(Panel).border(1.dp, Line, RoundedCornerShape(8.dp))
                        ) {
                            addressBooks.forEach { b ->
                                DropdownMenuItem(
                                    text = { Text(b.name, color = TextPrimary) },
                                    onClick = {
                                        targetImportBookId = b.id
                                        showBookMenu = false
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = { filePickerLauncher.launch("*/*") },
                        colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = TextPrimary),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (importFileName != null) "Choose different file" else "Select file to import", fontWeight = FontWeight.Medium)
                    }

                    if (importError != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(importError ?: "", color = Danger, style = MaterialTheme.typography.bodySmall)
                    }

                    importResult?.let { res ->
                        Spacer(modifier = Modifier.height(16.dp))
                        Surface(
                            color = Background,
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, AccentDim),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        "Found ${res.contacts.size} contact${if (res.contacts.size == 1) "" else "s"}",
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Format: ${res.format} (${importFileName ?: ""})", color = TextMuted, fontSize = 12.sp)
                                if (res.skipped > 0) {
                                    Text(
                                        "${res.skipped} had no name, email or phone number and will be skipped.",
                                        color = TextMuted,
                                        fontSize = 12.sp,
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                importProgress?.let { progress ->
                                    LinearProgressIndicator(
                                        progress = { progress.current.toFloat() / progress.total.coerceAtLeast(1) },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = Accent,
                                        trackColor = Surface
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text("Importing ${progress.current} of ${progress.total}...", color = TextMuted, fontSize = 12.sp)
                                    Spacer(modifier = Modifier.height(8.dp))
                                }

                                Button(
                                    onClick = { onImport(res.contacts, targetImportBookId) },
                                    enabled = !isLoading,
                                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Background, strokeWidth = 2.dp)
                                    } else {
                                        Text("Import ${res.contacts.size} contacts now", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // --- EXPORT VIEW ---
                    Text(
                        "Export your contacts for backup or transfer into other applications.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text("Export Format", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            Triple("vcf", "vCard (.vcf)", "Recommended"),
                            Triple("csv", "CSV (.csv)", "Spreadsheet"),
                            Triple("json", "JSON (.json)", "Sealbook")
                        ).forEach { (fmt, label, _) ->
                            val selected = exportFormat == fmt
                            FilterChip(
                                selected = selected,
                                onClick = { exportFormat = fmt },
                                label = { Text(label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Accent,
                                    selectedLabelColor = Background,
                                    containerColor = Surface,
                                    labelColor = TextMuted
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = if (selected) Accent else Line
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text("Scope", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Spacer(modifier = Modifier.height(6.dp))

                    var showExportBookMenu by remember { mutableStateOf(false) }
                    val currentExportBookName = if (exportTargetBookId == "all") "All Contacts"
                    else addressBooks.find { it.id == exportTargetBookId }?.name ?: "All Contacts"

                    Box {
                        OutlinedCard(
                            onClick = { showExportBookMenu = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.outlinedCardColors(containerColor = Background),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(currentExportBookName, color = TextPrimary, fontSize = 14.sp)
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextMuted)
                            }
                        }
                        DropdownMenu(
                            expanded = showExportBookMenu,
                            onDismissRequest = { showExportBookMenu = false },
                            modifier = Modifier.background(Panel).border(1.dp, Line, RoundedCornerShape(8.dp))
                        ) {
                            DropdownMenuItem(
                                text = { Text("All Contacts", color = TextPrimary) },
                                onClick = {
                                    exportTargetBookId = "all"
                                    showExportBookMenu = false
                                }
                            )
                            addressBooks.forEach { b ->
                                DropdownMenuItem(
                                    text = { Text(b.name, color = TextPrimary) },
                                    onClick = {
                                        exportTargetBookId = b.id
                                        showExportBookMenu = false
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = {
                            val res = onExport(exportFormat, if (exportTargetBookId == "all") null else exportTargetBookId)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = res.mimeType
                                putExtra(Intent.EXTRA_SUBJECT, res.filename)
                                putExtra(Intent.EXTRA_TEXT, res.data)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Export Contacts"))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export & Share", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = TextMuted)
            }
        }
    )
}
