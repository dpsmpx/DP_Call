// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.TranscriptDateRange
import java.time.LocalDate
import java.time.format.DateTimeParseException

@Composable
internal fun transcriptDateLabel(range: TranscriptDateRange): String = when {
    !range.active -> stringResource(R.string.archive_dates_all)
    range.from == null -> stringResource(R.string.archive_dates_until, range.through.toString())
    range.through == null -> stringResource(R.string.archive_dates_since, range.from.toString())
    range.from == range.through -> range.from.toString()
    else -> stringResource(R.string.archive_dates_between, range.from.toString(), range.through.toString())
}

private fun parseDay(text: String): LocalDate? {
    if (text.isBlank()) return null
    return try {
        LocalDate.parse(text.trim()).takeIf { it.year in 1..9999 }
    } catch (_: DateTimeParseException) {
        null
    }
}

@Composable
internal fun TranscriptDateFilter(range: TranscriptDateRange, enabled: Boolean, onApply: (TranscriptDateRange) -> Unit) {
    var open by remember(range) { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.archive_dates_filter, transcriptDateLabel(range)))
    }
    if (!open) return
    // Keep an uncommitted draft only while this private dialog is visible.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { open = false }
    var start by remember { mutableStateOf(range.from?.toString().orEmpty()) }
    var end by remember { mutableStateOf(range.through?.toString().orEmpty()) }
    val from = remember(start) { parseDay(start) }
    val through = remember(end) { parseDay(end) }
    val startError = start.isNotBlank() && from == null
    val endError = end.isNotBlank() && through == null
    val reversed = from != null && through != null && from > through

    DpDialog(
        bodyScrolls = true,
        onDismissRequest = { open = false },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.archive_dates_title)) },
        text = {
            Column(Modifier.verticalScroll(remember { ScrollState(0) }), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.archive_dates_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(start, { start = it.take(32) }, Modifier.fillMaxWidth(), singleLine = true,
                    isError = startError, label = { Text(stringResource(R.string.archive_dates_start)) })
                OutlinedTextField(end, { end = it.take(32) }, Modifier.fillMaxWidth(), singleLine = true,
                    isError = endError || reversed, label = { Text(stringResource(R.string.archive_dates_end)) })
                if (startError || endError || reversed) {
                    Text(stringResource(if (reversed) R.string.archive_dates_reversed else R.string.archive_dates_invalid),
                        color = MaterialTheme.colorScheme.error)
                }
                Row(Modifier.fillMaxWidth()) {
                    TextButton(onClick = {
                        start = LocalDate.now().toString()
                        end = start
                    }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.archive_task_today)) }
                    TextButton(onClick = {
                        val today = LocalDate.now()
                        start = today.minusDays(6).toString()
                        end = today.toString()
                    }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.archive_dates_week)) }
                }
                TextButton(onClick = { start = ""; end = "" }) { Text(stringResource(R.string.archive_dates_clear)) }
            }
        },
        confirmButton = {
            TextButton(enabled = enabled && !startError && !endError && !reversed, onClick = {
                open = false
                onApply(TranscriptDateRange(from, through))
            }) { Text(stringResource(R.string.saved_search_apply)) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } }
    )
}
