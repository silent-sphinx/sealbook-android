package com.sealbook.app.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.contact.DuplicateReview
import com.sealbook.app.data.contact.MergeSide
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.SbButton
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Faint
import com.sealbook.app.ui.theme.Panel
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

/**
 * Two cards that may be one person, with the one a merge keeps ticked. One pair
 * at a time, as on the desktop: a phone has no room to list them side by side,
 * so the two cards stack and the choice is a radio on each.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesSheet(
    review: DuplicateReview,
    contacts: List<Contact>,
    books: List<AddressBook>,
    busy: Boolean,
    errorMessage: String?,
    onKeep: (first: Boolean) -> Unit,
    onSkip: () -> Unit,
    onRuleOut: () -> Unit,
    onMerge: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sides = remember(review, contacts, books) { review.sides(contacts, books) }
    val (at, of) = review.position
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Faint) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Space.Lg)
                .padding(bottom = Space.Lg)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.Md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Merge contacts",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text("$at of $of", color = TextMuted, fontSize = FontSize.Caption)
            }
            if (review.reason.isNotEmpty()) {
                Text(review.reason, color = TextPrimary, fontSize = FontSize.Small)
            }
            if (errorMessage != null) {
                Text(errorMessage, color = Danger, fontSize = FontSize.Small)
            }

            sides.forEachIndexed { index, side ->
                SideCard(side = side, onChoose = { onKeep(index == 0) })
            }

            Text(
                "Their details are joined on the contact you keep. The other contact goes to the trash, " +
                    "where you can restore it, and anything that linked to it links to the one you keep.",
                color = TextMuted,
                fontSize = FontSize.Caption,
            )

            SbButton(
                text = "Merge",
                onClick = onMerge,
                enabled = sides.size == 2 && !busy,
                busy = busy,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Space.Sm), modifier = Modifier.fillMaxWidth()) {
                SbButton(
                    text = "Not the same",
                    onClick = onRuleOut,
                    tone = ButtonTone.Secondary,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                )
                if (review.canStep) {
                    SbButton(
                        text = "Skip",
                        onClick = onSkip,
                        tone = ButtonTone.Secondary,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SideCard(side: MergeSide, onChoose: () -> Unit) {
    val colors = SealbookTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Radius.Md)
            .background(colors.panelTint)
            .border(if (side.keep) 2.dp else 1.dp, if (side.keep) Accent else colors.dividerStrong, Radius.Md)
            .selectable(selected = side.keep, role = Role.RadioButton, onClick = onChoose)
            .padding(Space.Md),
        verticalAlignment = Alignment.Top,
    ) {
        ContactAvatar(name = side.contact.name, avatar = side.contact.avatar, size = 40.dp)
        Spacer(Modifier.width(Space.Md))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                side.contact.name,
                color = TextPrimary,
                fontSize = FontSize.Small,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (side.bookName.isNotEmpty()) {
                Text(side.bookName, color = TextMuted, fontSize = FontSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (side.detail.isNotEmpty()) {
                Spacer(Modifier.height(Space.Xs))
                side.detail.forEach { line ->
                    Text(line, color = TextMuted, fontSize = FontSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(Space.Xs))
            Text(
                if (side.keep) "Keep this one" else "Merge into the other",
                color = if (side.keep) TextPrimary else TextMuted,
                fontSize = FontSize.Caption,
            )
        }
        // The whole card is the target, so the radio only shows the choice.
        RadioButton(selected = side.keep, onClick = null)
    }
}
