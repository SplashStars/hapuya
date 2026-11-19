package com.hapuya.android.ui

import com.hapuya.android.core.t
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

private fun LocalDate.utcMillis() = atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
private fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickDate(initial: LocalDate, today: LocalDate, onPicked: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.utcMillis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.utcMillis()
            override fun isSelectableYear(year: Int) = year >= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { onPicked(it.utcDate()) } }, enabled = state.selectedDateMillis != null) { Text(t("Next")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    ) { DatePicker(state = state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickTime(initial: LocalTime, title: String, onPicked: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPicked(LocalTime.of(state.hour, state.minute)) }) { Text(t("Done")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
        title = { Text(title, style = MaterialTheme.typography.labelLarge) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(state = state)
            }
        },
    )
}

/** Date first, then time. [timeOnly] keeps the date (alarms for "today or tomorrow" are worked out by the caller). */
@Composable
fun PickDateTime(initial: LocalDateTime, now: LocalDateTime, timeOnly: Boolean = false, onPicked: (LocalDateTime) -> Unit, onDismiss: () -> Unit) {
    var date by remember { mutableStateOf(if (timeOnly) initial.toLocalDate() else null) }
    val d = date
    if (d == null) PickDate(initial.toLocalDate(), now.toLocalDate(), onPicked = { date = it }, onDismiss = onDismiss)
    else PickTime(initial.toLocalTime(), if (timeOnly) t("Pick a time") else Fmt2.day(d, now.toLocalDate()), onPicked = { t ->
        // A time-only pick that has already passed today means tomorrow.
        val at = d.atTime(t).let { if (timeOnly && it <= now) it.plusDays(1) else it }
        onPicked(at)
    }, onDismiss = onDismiss)
}

/** Small alias so this file reads well. */
private object Fmt2 { fun day(d: LocalDate, today: LocalDate) = com.hapuya.android.core.Fmt.day(d, today) }

@Composable
fun LabelRow(content: @Composable () -> Unit) {
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}
