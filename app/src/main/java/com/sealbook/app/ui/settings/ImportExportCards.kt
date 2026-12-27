package com.sealbook.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.SbButton
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.components.sealbookFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.OnFilesPicked
import com.sealbook.app.ui.components.PickSlot

/** A file an export hands to the system's save dialog. */
internal data class ExportFile(val filename: String, val mimeType: String, val text: String)

internal data class DropdownOption<out T>(val value: T, val label: String, val depth: Int = 0)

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

/**
 * The import half of a section's settings: what to import into, then the file.
 * [onFile] returns a message when the file cannot be used, which the card shows.
 * [selection] is what [targets] currently holds; [onRestoreSelection] puts it back
 * when the screen was rebuilt while the file was being chosen, once [ready].
 * [review] follows the button, for sections that read the file and ask before writing.
 */
@Composable
internal fun ImportCard(
    noun: String,
    sources: String,
    mimeTypes: Array<String>,
    enabled: Boolean,
    onFile: (Uri) -> String?,
    ready: Boolean,
    selection: List<String>,
    onRestoreSelection: (List<String>) -> Unit,
    targets: @Composable ColumnScope.() -> Unit,
    review: @Composable ColumnScope.() -> Unit = {},
) {
    var error by remember { mutableStateOf<String?>(null) }
    val picks = LocalFilePicks.current
    val slot = PickSlot.import(noun)
    OnFilesPicked(slot, ready) { uris, saved ->
        onRestoreSelection(saved)
        error = try {
            onFile(uris.first())
        } catch (e: Exception) {
            "Could not read the file: ${e.message}"
        }
    }
    VaultSettingsCard(title = "Import $noun", subtitle = "From $sources.") {
        targets()
        SbButton(
            text = "Choose a file",
            onClick = {
                error = null
                picks.pick(slot, selection) { document.launch(mimeTypes) }
            },
            icon = Icons.Default.FileUpload,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            tone = ButtonTone.Secondary,
        )
        error?.let { VaultSettingsNotice(message = it, tone = Tone.Error, onDismiss = { error = null }) }
        review()
    }
}

/**
 * The export half of a section's settings: what to export and in which format,
 * then a save dialog. [available] is how many items the current choice covers.
 */
@Composable
internal fun ExportCard(
    noun: String,
    available: Int,
    onExport: () -> ExportFile,
    choices: @Composable ColumnScope.() -> Unit,
) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<ExportFile?>(null) }
    var notice by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(CreateFileContract()) { uri ->
        val file = pending
        pending = null
        if (uri == null || file == null) return@rememberLauncherForActivityResult
        notice = try {
            val stream = context.contentResolver.openOutputStream(uri)
                ?: throw java.io.IOException("The chosen location could not be opened.")
            stream.use { it.write(file.text.toByteArray(Charsets.UTF_8)) }
            "Saved ${file.filename}." to false
        } catch (e: Exception) {
            "Could not save the file: ${e.message}" to true
        }
    }

    VaultSettingsCard(
        title = "Export $noun",
        subtitle = "Saved as a file. It leaves the vault unencrypted, so keep it somewhere you trust.",
    ) {
        choices()
        SbButton(
            text = "Export & save",
            onClick = {
                notice = null
                val file = onExport()
                pending = file
                saveLauncher.launch(file)
            },
            icon = Icons.Default.FileDownload,
            enabled = available > 0,
            modifier = Modifier.fillMaxWidth(),
        )
        if (available == 0) {
            Text("Nothing to export here yet.", color = TextMuted, fontSize = FontSize.Caption)
        }
        notice?.let { (message, isError) ->
            VaultSettingsNotice(message = message, tone = if (isError) Tone.Error else Tone.Success, onDismiss = { notice = null })
        }
    }
}

/** The step between reading a file and writing it, shown inside [ImportCard]. */
@Composable
internal fun ImportReview(
    title: String,
    subtitle: String?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = Radius.Md
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(shape)
            .background(Background)
            .border(1.dp, AccentDim, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = TextPrimary, fontSize = FontSize.Body, fontWeight = FontWeight.SemiBold)
        subtitle?.let { Text(it, color = TextMuted, fontSize = FontSize.Caption) }
        content()
    }
}

@Composable
internal fun ImportReviewActions(
    confirmLabel: String,
    confirmEnabled: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
        SbButton(
            text = "Cancel",
            onClick = onCancel,
            modifier = Modifier.weight(1f),
            tone = ButtonTone.Secondary,
        )
        SbButton(
            text = confirmLabel,
            onClick = onConfirm,
            enabled = confirmEnabled,
            modifier = Modifier.weight(2f).height(44.dp),
        )
    }
}

/** A read-only dropdown in the settings forms. With one option it is shown as fixed text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> SettingsDropdown(
    label: String,
    options: List<DropdownOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    placeholder: String = "Select",
) {
    var open by remember { mutableStateOf(false) }
    val choosable = options.size > 1
    ExposedDropdownMenuBox(expanded = open && choosable, onExpandedChange = { open = it && choosable }) {
        OutlinedTextField(
            value = options.firstOrNull { it.value == selected }?.label ?: placeholder,
            onValueChange = {},
            readOnly = true,
            label = { Text(label, fontSize = FontSize.Caption) },
            trailingIcon = if (choosable) {
                { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) }
            } else {
                null
            },
            singleLine = true,
            shape = Radius.Md,
            colors = sealbookFieldColors(),
            textStyle = LocalTextStyle.current.copy(fontSize = FontSize.Body),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open && choosable, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text("${"  ".repeat(option.depth)}${option.label}", color = TextPrimary) },
                    onClick = {
                        onSelect(option.value)
                        open = false
                    },
                )
            }
        }
    }
}

/** CreateDocument with the MIME type chosen per file, since one screen can save several formats. */
private class CreateFileContract : ActivityResultContract<ExportFile, Uri?>() {
    override fun createIntent(context: Context, input: ExportFile): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.mimeType)
            .putExtra(Intent.EXTRA_TITLE, input.filename)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        intent?.takeIf { resultCode == Activity.RESULT_OK }?.data
}
