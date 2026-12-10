package com.khanqah.admin.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// The day a recording was made, kept apart from its title. The server stores it as a plain
// date (recorded_on, "yyyy-MM-dd"), so no time zone is involved anywhere below.

private val DISPLAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** "10 Dec 2026". */
fun LocalDate.display(): String = format(DISPLAY)

/** The date picker works in UTC milliseconds; midnight UTC of the same calendar day. */
fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun dateFromPickerMillis(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/** The date the server sent, or null if it is missing or not a date. */
fun parseRecordedOn(value: String?): LocalDate? =
    value?.take(10)?.let { try { LocalDate.parse(it) } catch (_: Exception) { null } }

/** A recording cannot be made in the future, so the picker stops at [today]. */
@OptIn(ExperimentalMaterial3Api::class)
class UpToToday(private val today: LocalDate) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = !dateFromPickerMillis(utcTimeMillis).isAfter(today)
    override fun isSelectableYear(year: Int) = year <= today.year
}

/** A read-only field showing [date]; tapping it opens a calendar for picking another day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingDateField(
    date: LocalDate,
    onChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Recording / session date",
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
) {
    var open by remember { mutableStateOf(false) }

    Box(modifier) {
        OutlinedTextField(
            value = date.display(),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Outlined.CalendarMonth, contentDescription = "Pick a date") },
            colors = colors,
            modifier = Modifier.fillMaxWidth(),
        )
        // A text field swallows taps itself, so open the calendar from an overlay on top of it.
        Box(
            Modifier.matchParentSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { open = true },
        )
    }

    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.toPickerMillis(),
            selectableDates = UpToToday(LocalDate.now()),
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { onChange(dateFromPickerMillis(it)) }
                        open = false
                    },
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        ) { DatePicker(state = state) }
    }
}
