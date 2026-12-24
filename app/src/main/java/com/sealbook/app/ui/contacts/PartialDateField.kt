package com.sealbook.app.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.contact.ContactProfileSerialization.DateParts
import com.sealbook.app.ui.theme.*
import java.time.Month
import java.util.Locale

/**
 * A date at year, month or day precision, entered as day, month and year to
 * match the web client. A blank day stores `YYYY-MM` and a blank month `YYYY`.
 * With [allowNoYear], a day and month with the year left blank store as
 * `--MM-DD`, for a birthday whose year is not known.
 *
 * The parts keep a draft while the year is incomplete, as nothing can be
 * stored without one. The stored value wins whenever it holds a date, so an
 * edit from elsewhere shows without a resync. A value that is not an ISO date
 * stays editable as text.
 */
@Composable
internal fun PartialDateField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    allowNoYear: Boolean = false,
) {
    val stored = ContactProfileSerialization.dateParts(value)
    if (value.isNotEmpty() && stored == null) {
        PillInput(label = label, value = value, onValueChange = onValueChange, modifier = modifier)
        return
    }

    var draft by remember { mutableStateOf(stored ?: DateParts()) }
    val shown = stored ?: draft

    fun commit(next: DateParts) {
        val fixed = ContactProfileSerialization.normalize(next)
        draft = fixed
        onValueChange(fixed.store(allowNoYear))
    }

    val yearSource = remember { MutableInteractionSource() }
    val yearFocused by yearSource.collectIsFocusedAsState()
    var dayOpen by remember { mutableStateOf(false) }
    var monthOpen by remember { mutableStateOf(false) }
    val active = yearFocused || dayOpen || monthOpen
    val locale = LocalConfiguration.current.locales[0]

    Row(
        modifier = modifier
            .height(40.dp)
            .fillMaxWidth()
            .clip(Radius.Md)
            .border(1.dp, if (active) Accent else SealbookTheme.colors.dividerStrong, Radius.Md)
            .background(Background),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = TextMuted,
            fontSize = FontSize.Caption,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier
                .padding(start = 6.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Surface)
                .padding(horizontal = 7.dp, vertical = 3.dp),
        )
        Spacer(Modifier.weight(1f))

        Box {
            Segment(
                text = shown.day.takeIf { it.isNotEmpty() }?.toInt()?.toString() ?: "Day",
                set = shown.day.isNotEmpty(),
                enabled = shown.month.isNotEmpty(),
                description = "$label day",
                width = 44.dp,
                onClick = { dayOpen = true },
            )
            DropdownMenu(expanded = dayOpen, onDismissRequest = { dayOpen = false }, containerColor = Elevated) {
                val days = (1..ContactProfileSerialization.daysIn(shown.year, shown.month)).map { "%02d".format(it) }
                GridMenu(
                    options = days.map { it to it.toInt().toString() },
                    selected = shown.day,
                    columns = 7,
                    cellWidth = 40.dp,
                    onPick = { day ->
                        commit(shown.copy(day = day))
                        dayOpen = false
                    },
                )
            }
        }
        Divider()
        Box {
            Segment(
                text = shown.month.takeIf { it.isNotEmpty() }?.let { monthName(it, locale) } ?: "Month",
                set = shown.month.isNotEmpty(),
                enabled = true,
                description = "$label month",
                width = 56.dp,
                onClick = { monthOpen = true },
            )
            DropdownMenu(expanded = monthOpen, onDismissRequest = { monthOpen = false }, containerColor = Elevated) {
                GridMenu(
                    options = (1..12).map { "%02d".format(it) to monthName("%02d".format(it), locale) },
                    selected = shown.month,
                    columns = 3,
                    cellWidth = 64.dp,
                    onPick = { month ->
                        commit(shown.copy(month = month))
                        monthOpen = false
                    },
                )
            }
        }
        Divider()
        BasicTextField(
            value = shown.year,
            onValueChange = { typed -> commit(shown.copy(year = typed.filter(Char::isDigit).take(4))) },
            interactionSource = yearSource,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            textStyle = TextStyle(fontFamily = Inter, color = TextPrimary, fontSize = FontSize.Body, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier
                .width(56.dp)
                .semantics { contentDescription = "$label year" },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.Center) {
                    if (shown.year.isEmpty()) {
                        Text("Year", color = Faint, fontSize = FontSize.Body)
                    }
                    inner()
                }
            },
        )
    }
}

private fun monthName(month: String, locale: Locale): String =
    Month.of(month.toInt()).getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE, locale)

@Composable
private fun Segment(
    text: String,
    set: Boolean,
    enabled: Boolean,
    description: String,
    width: Dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .clickable(enabled = enabled, onClick = onClick)
            .semantics {
                contentDescription = description
                stateDescription = if (set) text else "Not set"
                role = Role.DropdownList
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = when {
                !enabled -> TextMuted.copy(alpha = 0.35f)
                set -> TextPrimary
                else -> TextMuted.copy(alpha = 0.7f)
            },
            fontSize = FontSize.Body,
            maxLines = 1,
        )
    }
}

@Composable
private fun Divider() {
    Box(
        Modifier
            .width(1.dp)
            .height(20.dp)
            .background(SealbookTheme.colors.divider),
    )
}

/** A "None" row over a grid of options; picking None passes a blank value. */
@Composable
private fun GridMenu(
    options: List<Pair<String, String>>,
    selected: String,
    columns: Int,
    cellWidth: Dp,
    onPick: (String) -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 6.dp)) {
        Box(
            modifier = Modifier
                .width(cellWidth * columns)
                .height(36.dp)
                .clip(Radius.Sm)
                .clickable { onPick("") }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text("None", color = if (selected.isEmpty()) Accent else TextMuted, fontSize = FontSize.Body)
        }
        options.chunked(columns).forEach { row ->
            Row {
                row.forEach { (value, label) ->
                    val picked = value == selected
                    Box(
                        modifier = Modifier
                            .size(width = cellWidth, height = 40.dp)
                            .clip(Radius.Sm)
                            .background(if (picked) Accent.copy(alpha = 0.15f) else Elevated)
                            .clickable { onPick(value) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (picked) Accent else TextPrimary,
                            fontSize = FontSize.Body,
                            fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}
