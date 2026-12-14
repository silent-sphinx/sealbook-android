package com.sealbook.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.DividerStrong
import com.sealbook.app.ui.theme.Panel
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

/**
 * The one container for editing an item with more than a couple of fields.
 *
 * Every create and edit form (task, bookmark, event, contact) sits in this
 * sheet so they open, scroll and finish the same way: a title, the fields, a
 * pinned footer with an optional destructive action at the start and
 * Cancel then the primary action at the end. Quick single-field edits stay in
 * dialogs.
 *
 * While [busy] the sheet cannot be swiped or tapped away, so a save in flight
 * is never abandoned half way.
 *
 * @param scrollable false when the content scrolls itself (the contact form),
 *   in which case [fillHeight] should be true so it has a bounded height.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormSheet(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    confirmEnabled: Boolean = true,
    busy: Boolean = false,
    error: String? = null,
    cancelLabel: String = "Cancel",
    onDelete: (() -> Unit)? = null,
    deleteLabel: String = "Delete",
    fillHeight: Boolean = false,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val locked by rememberUpdatedState(busy)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !locked },
    )

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        containerColor = Panel,
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .then(if (fillHeight) Modifier.fillMaxHeight(0.92f) else Modifier)
                .imePadding(),
        ) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = FontSize.Headline,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = Space.Gutter).padding(bottom = Space.Md),
            )
            Column(
                modifier = Modifier
                    .weight(1f, fill = fillHeight)
                    .fillMaxWidth()
                    .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .then(if (scrollable) Modifier.padding(horizontal = Space.Gutter) else Modifier),
                verticalArrangement = if (scrollable) Arrangement.spacedBy(10.dp) else Arrangement.Top,
                content = content,
            )
            if (error != null) {
                Text(
                    text = error,
                    color = Danger,
                    fontSize = FontSize.Caption,
                    modifier = Modifier.padding(horizontal = Space.Gutter).padding(top = Space.Sm),
                )
            }
            FormFooter(
                confirmLabel = confirmLabel,
                onConfirm = onConfirm,
                onCancel = onDismiss,
                cancelLabel = cancelLabel,
                confirmEnabled = confirmEnabled,
                busy = busy,
                onDelete = onDelete,
                deleteLabel = deleteLabel,
            )
        }
    }
}

@Composable
private fun FormFooter(
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    cancelLabel: String,
    confirmEnabled: Boolean,
    busy: Boolean,
    onDelete: (() -> Unit)?,
    deleteLabel: String,
) {
    androidx.compose.material3.HorizontalDivider(
        thickness = 1.dp,
        color = DividerStrong,
        modifier = Modifier.padding(top = Space.Md),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.Md, vertical = Space.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.Sm),
    ) {
        if (onDelete != null) {
            TextButton(onClick = onDelete, enabled = !busy) {
                Text(deleteLabel, color = Danger, fontSize = FontSize.Body)
            }
        }
        Row(modifier = Modifier.weight(1f)) {}
        TextButton(onClick = onCancel, enabled = !busy) {
            Text(cancelLabel, color = TextMuted, fontSize = FontSize.Body)
        }
        SbButton(
            text = confirmLabel,
            onClick = onConfirm,
            enabled = confirmEnabled,
            busy = busy,
        )
    }
}
