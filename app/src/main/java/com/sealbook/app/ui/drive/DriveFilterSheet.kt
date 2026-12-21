package com.sealbook.app.ui.drive

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.drive.DriveDateFilter
import com.sealbook.app.data.drive.DriveFileNames
import com.sealbook.app.data.drive.DriveFilter
import com.sealbook.app.data.drive.DriveFilters
import com.sealbook.app.data.drive.DriveKindFilter
import com.sealbook.app.data.drive.DriveSizeFilter
import com.sealbook.app.ui.components.SbChip
import com.sealbook.app.ui.theme.*

/** Where a search looks, when that is a choice, then the filters in force, each of which a tap takes off. */
@Composable
internal fun SearchChips(
    filters: DriveFilters,
    folderName: String?,
    onlyHere: Boolean,
    onOnlyHere: (Boolean) -> Unit,
    onRemove: (DriveFilter) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.Lg),
        horizontalArrangement = Arrangement.spacedBy(Space.Sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (folderName != null) {
            SbChip("Everywhere", selected = !onlyHere, onClick = { onOnlyHere(false) })
            SbChip("In ${DriveFileNames.forDisplay(folderName)}", selected = onlyHere, onClick = { onOnlyHere(true) })
        }
        filters.picked.forEach { filter ->
            SbChip(filter.label, selected = true, onClick = { onRemove(filter) }, icon = Icons.Default.Close)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DriveFilterSheet(
    filters: DriveFilters,
    onToggle: (DriveFilter) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Faint) },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = Space.Lg, end = Space.Lg, bottom = Space.Lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Filter", color = TextPrimary, fontSize = FontSize.Title, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClear, enabled = filters.picked.isNotEmpty()) {
                    Text("Clear", color = if (filters.picked.isEmpty()) Faint else Accent, fontSize = FontSize.Small)
                }
            }
            FilterGroup("Type", DriveKindFilter.entries, filters.kind, onToggle)
            FilterGroup("Changed", DriveDateFilter.entries, filters.date, onToggle)
            FilterGroup("Size", DriveSizeFilter.entries, filters.size, onToggle)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroup(title: String, choices: List<DriveFilter>, picked: DriveFilter?, onToggle: (DriveFilter) -> Unit) {
    Text(title, color = TextMuted, fontSize = FontSize.Caption, modifier = Modifier.padding(top = 12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.Sm)) {
        choices.forEach { choice -> SbChip(choice.label, selected = choice == picked, onClick = { onToggle(choice) }) }
    }
}
