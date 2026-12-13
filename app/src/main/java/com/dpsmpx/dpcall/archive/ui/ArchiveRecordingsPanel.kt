// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.util.UUID
import android.content.Context
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ColumnScope.ArchiveRecordingsPanel(
    context: Context, rows: List<ArchiveRecording>, busy: Boolean, canBatch: Boolean,
    confirmBatch: List<UUID>?, onRequestBatch: (List<UUID>) -> Unit,
    onConfirmBatch: (List<UUID>) -> Unit, onDismissBatch: () -> Unit,
    onPlay: (ArchiveRecording) -> Unit, onTranscript: (ArchiveRecording) -> Unit
) {
    var query by remember { mutableStateOf("") }
    OutlinedTextField(query, { query = it.take(256) }, Modifier.fillMaxWidth(),
        singleLine = true, label = { Text(stringResource(R.string.archive_search)) })
    val filtered = remember(rows, query) { ArchiveCatalog.filter(rows, query) }
    if (canBatch && filtered.isNotEmpty()) {
        Button(enabled = !busy && filtered.size <= PendingAsrQueue.MAX_RECORDS,
            onClick = { onRequestBatch(filtered.map { it.id }) }) { Text(stringResource(R.string.archive_batch_transcribe,filtered.size)) }
    }
    confirmBatch?.let { ids ->
        AlertDialog(onDismissRequest = { onDismissBatch() },
            title = { Text(stringResource(R.string.archive_batch_transcribe,ids.size)) },
            text = { Text(stringResource(R.string.archive_batch_confirm)) },
            confirmButton = { TextButton(onClick = { onConfirmBatch(ids) }) { Text(stringResource(R.string.archive_transcribe)) } },
            dismissButton = { TextButton(onClick = { onDismissBatch() }) { Text(stringResource(R.string.close)) } })
    }
    if (filtered.isEmpty()) Text(stringResource(R.string.archive_empty))
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(filtered, key = { it.id.toString() }) { record ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(record.displayName, style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { onPlay(record) }, enabled = !busy) { Text(stringResource(R.string.archive_play)) }
                        TextButton(onClick = { onTranscript(record) }, enabled = !busy) { Text(stringResource(R.string.archive_transcript)) }
                    }
                    Text(stringResource(R.string.archive_size,
                        android.text.format.Formatter.formatShortFileSize(context, record.byteCount),
                        DateFormat.getDateTimeInstance().format(Date(record.sourceModifiedAtMs ?: record.importedAtMs))),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
