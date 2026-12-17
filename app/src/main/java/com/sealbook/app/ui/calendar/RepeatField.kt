package com.sealbook.app.ui.calendar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.FontSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.calendar.Recurrence
import com.sealbook.app.data.model.NthWeekday
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import com.sealbook.app.ui.components.sealbookFieldColors
import java.time.LocalDate

/**
 * The shortcut that would have produced [rule], so reopening an event or a
 * task shows the choice it was made with instead of "Custom".
 */
fun repeatChoiceOf(rule: RecurrenceRule?): RepeatChoice = when {
    rule == null -> RepeatChoice.NONE
    rule.frequency == RecurrenceFrequency.DAILY && (rule.interval ?: 1) == 1 -> RepeatChoice.DAILY
    rule.frequency == RecurrenceFrequency.WEEKLY && rule.weekdays?.sorted() == listOf(1, 2, 3, 4, 5) ->
        RepeatChoice.WEEKDAY
    rule.frequency == RecurrenceFrequency.WEEKLY && (rule.interval ?: 1) == 1 -> RepeatChoice.WEEKLY
    rule.frequency == RecurrenceFrequency.MONTHLY && rule.nthWeekday != null -> RepeatChoice.MONTHLY_NTH
    rule.frequency == RecurrenceFrequency.MONTHLY && (rule.interval ?: 1) == 1 -> RepeatChoice.MONTHLY_DATE
    rule.frequency == RecurrenceFrequency.YEARLY && (rule.interval ?: 1) == 1 -> RepeatChoice.YEARLY
    else -> RepeatChoice.CUSTOM
}

/** The rule a choice stands for, counted from [start]. */
fun RepeatChoice.ruleFor(
    start: LocalDate,
    customFrequency: RecurrenceFrequency,
    customInterval: Int,
): RecurrenceRule? {
    val weekday = Recurrence.weekdayOf(start)
    return when (this) {
        RepeatChoice.NONE -> null
        RepeatChoice.DAILY -> RecurrenceRule(RecurrenceFrequency.DAILY)
        RepeatChoice.WEEKDAY -> RecurrenceRule(RecurrenceFrequency.WEEKLY, weekdays = listOf(1, 2, 3, 4, 5))
        RepeatChoice.WEEKLY -> RecurrenceRule(RecurrenceFrequency.WEEKLY, weekdays = listOf(weekday))
        RepeatChoice.MONTHLY_DATE -> RecurrenceRule(RecurrenceFrequency.MONTHLY, dayOfMonth = start.dayOfMonth)
        RepeatChoice.MONTHLY_NTH -> RecurrenceRule(
            RecurrenceFrequency.MONTHLY,
            // Which occurrence of this weekday in the month the start falls on.
            nthWeekday = NthWeekday(((start.dayOfMonth - 1) / 7) + 1, weekday),
        )

        RepeatChoice.YEARLY -> RecurrenceRule(RecurrenceFrequency.YEARLY)
        RepeatChoice.CUSTOM -> RecurrenceRule(
            frequency = customFrequency,
            interval = customInterval.coerceAtLeast(1),
            weekdays = if (customFrequency == RecurrenceFrequency.WEEKLY) listOf(weekday) else null,
        )
    }
}

internal fun periodLabel(frequency: RecurrenceFrequency): String = when (frequency) {
    RecurrenceFrequency.DAILY -> "day(s)"
    RecurrenceFrequency.WEEKLY -> "week(s)"
    RecurrenceFrequency.MONTHLY -> "month(s)"
    RecurrenceFrequency.YEARLY -> "year(s)"
}

/** The repeat dropdown, and the interval and period fields under "Custom". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepeatField(
    choice: RepeatChoice,
    customFrequency: RecurrenceFrequency,
    customInterval: Int,
    onChoice: (RepeatChoice) -> Unit,
    onCustom: (RecurrenceFrequency, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var repeatMenu by remember { mutableStateOf(false) }
    var frequencyMenu by remember { mutableStateOf(false) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ExposedDropdownMenuBox(expanded = repeatMenu, onExpandedChange = { repeatMenu = it }) {
            OutlinedTextField(
                value = choice.label,
                onValueChange = {},
                readOnly = true,
                label = { Text("Repeat", fontSize = FontSize.Caption) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = repeatMenu) },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(fontSize = FontSize.Body),
                shape = Radius.Md,
                colors = sealbookFieldColors(),
                modifier = Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded = repeatMenu, onDismissRequest = { repeatMenu = false }) {
                RepeatChoice.entries.forEach { entry ->
                    DropdownMenuItem(
                        text = { Text(entry.label, fontSize = FontSize.Body) },
                        onClick = {
                            onChoice(entry)
                            repeatMenu = false
                        },
                    )
                }
            }
        }

        if (choice == RepeatChoice.CUSTOM) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = customInterval.toString(),
                    onValueChange = { value ->
                        onCustom(customFrequency, value.filter { it.isDigit() }.take(2).toIntOrNull() ?: 1)
                    },
                    label = { Text("Every", fontSize = FontSize.Caption) },
                    singleLine = true,
                    shape = Radius.Md,
                    colors = sealbookFieldColors(),
                    textStyle = LocalTextStyle.current.copy(fontSize = FontSize.Body),
                    modifier = Modifier.weight(1f),
                )
                ExposedDropdownMenuBox(
                    expanded = frequencyMenu,
                    onExpandedChange = { frequencyMenu = it },
                    modifier = Modifier.weight(1.4f),
                ) {
                    OutlinedTextField(
                        value = periodLabel(customFrequency),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Period", fontSize = FontSize.Caption) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = frequencyMenu) },
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(fontSize = FontSize.Body),
                        shape = Radius.Md,
                        colors = sealbookFieldColors(),
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = frequencyMenu, onDismissRequest = { frequencyMenu = false }) {
                        RecurrenceFrequency.entries.forEach { frequency ->
                            DropdownMenuItem(
                                text = { Text(periodLabel(frequency), fontSize = FontSize.Body) },
                                onClick = {
                                    onCustom(frequency, customInterval)
                                    frequencyMenu = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
