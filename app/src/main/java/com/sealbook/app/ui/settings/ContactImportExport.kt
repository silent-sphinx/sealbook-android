package com.sealbook.app.ui.settings

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import com.sealbook.app.data.contact.ImportHeld
import com.sealbook.app.data.importer.ExportResult
import com.sealbook.app.data.importer.ImportExportManager
import com.sealbook.app.data.importer.ImportResult
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_ID

private const val ALL_BOOKS = "all"

/** The Contacts page's import and export cards, laid out like every other section's. */
@Composable
internal fun ContactImportExport(
    addressBooks: List<AddressBook>,
    contacts: List<Contact>,
    selectedBookId: String,
    isLoading: Boolean,
    onImport: (contacts: List<ContactDraft>, targetBookId: String) -> Unit,
    onExport: (format: String, targetBookId: String?) -> ExportResult,
) {
    val context = LocalContext.current
    var importBookId by remember {
        mutableStateOf(if (selectedBookId == ALL_BOOKS) DEFAULT_ADDRESS_BOOK_ID else selectedBookId)
    }
    var importResult by remember { mutableStateOf<ImportResult?>(null) }
    var importFileName by remember { mutableStateOf<String?>(null) }
    var exportFormat by remember { mutableStateOf("vcf") }
    var exportBookId by remember { mutableStateOf(ALL_BOOKS) }

    val bookOptions = addressBooks.map { DropdownOption(it.id, it.name) }
    val exportCount = contacts.count { exportBookId == ALL_BOOKS || it.addressBookId == exportBookId }

    ImportCard(
        noun = "contacts",
        sources = "vCard (.vcf), CSV (.csv) or a Sealbook JSON export (.json)",
        mimeTypes = arrayOf("text/vcard", "text/x-vcard", "text/csv", "text/comma-separated-values", "application/json", "*/*"),
        enabled = !isLoading,
        onFile = { uri ->
            importResult = null
            val size = getFileSizeFromUri(context, uri)
            if (size != null && size > ImportExportManager.MAX_IMPORT_BYTES) {
                return@ImportCard "Import files must be 5 MB or smaller."
            }
            val name = getFileNameFromUri(context, uri)
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return@ImportCard "The file could not be opened."
            val result = ImportExportManager.parseImportContent(name, text, importBookId)
            if (result.contacts.isEmpty()) {
                "No contacts could be read from “$name”."
            } else {
                importFileName = name
                importResult = result
                null
            }
        },
        ready = addressBooks.isNotEmpty(),
        selection = listOf(importBookId),
        onRestoreSelection = { (id) -> importBookId = id },
        targets = {
            SettingsDropdown(
                label = "Import into",
                options = bookOptions,
                selected = importBookId,
                onSelect = { importBookId = it },
                placeholder = "Select an address book",
            )
        },
        review = {
            importResult?.let { result ->
                val split by produceState<ImportHeld.Split?>(null, result, importBookId, contacts) {
                    value = withContext(Dispatchers.Default) {
                        ImportHeld.split(result.contacts, contacts, importBookId)
                    }
                }
                val count = split?.kept?.size ?: result.contacts.size
                val noun = "contact${if (count == 1) "" else "s"}"
                ImportReview(
                    title = "${result.contacts.size} contact${if (result.contacts.size == 1) "" else "s"} found",
                    subtitle = listOfNotNull(
                        "Read from “${importFileName ?: "file"}” as ${result.format}.",
                        split?.held?.takeIf { it > 0 }
                            ?.let { "$it already in this address book will be left out." },
                        result.skipped.takeIf { it > 0 }
                            ?.let { "$it had no name, email or phone number and will be skipped." },
                    ).joinToString(" "),
                ) {
                    ImportReviewActions(
                        confirmLabel = "Import $count $noun",
                        confirmEnabled = !isLoading && split?.kept?.isNotEmpty() == true,
                        onCancel = {
                            importResult = null
                            importFileName = null
                        },
                        onConfirm = {
                            split?.let { onImport(it.kept, importBookId) }
                            importResult = null
                            importFileName = null
                        },
                    )
                }
            }
        },
    )

    ExportCard(
        noun = "contacts",
        available = exportCount,
        onExport = {
            val result = onExport(exportFormat, exportBookId.takeIf { it != ALL_BOOKS })
            ExportFile(result.filename, result.mimeType, result.data)
        },
        choices = {
            SettingsDropdown(
                label = "Export from",
                options = listOf(DropdownOption(ALL_BOOKS, "All address books")) + bookOptions,
                selected = exportBookId,
                onSelect = { exportBookId = it },
            )
            SettingsDropdown(
                label = "Format",
                options = listOf(
                    DropdownOption("vcf", "vCard (.vcf)"),
                    DropdownOption("csv", "CSV (.csv)"),
                    DropdownOption("json", "Sealbook JSON (.json)"),
                ),
                selected = exportFormat,
                onSelect = { exportFormat = it },
            )
        },
    )
}
