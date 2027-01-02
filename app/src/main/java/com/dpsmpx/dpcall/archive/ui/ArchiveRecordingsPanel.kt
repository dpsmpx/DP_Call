// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Label
import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.PlayArrow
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
internal fun ArchiveRecordingsPanel(
    modifier: Modifier,
    context: Context, rows: List<ArchiveRecording>, busy: Boolean, canBatch: Boolean,
    confirmBatch: List<UUID>?, onRequestBatch: (List<UUID>) -> Unit,
    onConfirmBatch: (List<UUID>) -> Unit, onDismissBatch: () -> Unit,
    onPlay: (ArchiveRecording) -> Unit, onTranscript: (ArchiveRecording) -> Unit,
    labels:List<RecordingLabel>?,labelsFailed:Boolean,onLoadLabels:()->Unit,onEditLabel:(ArchiveRecording)->Unit
) {
    var query by remember { mutableStateOf("") }
    OutlinedTextField(query, { query = it.take(256) }, Modifier.fillMaxWidth(),
        singleLine = true, label = { Text(stringResource(R.string.archive_search)) },
        trailingIcon = {
            IconButton(enabled = !busy, onClick = onLoadLabels) {
                if (labels == null) Icon(Icons.Default.Label, stringResource(R.string.home_recording_labels_load))
                else Icon(Icons.Default.Refresh, stringResource(R.string.home_audio_reload))
            }
        })
    val labelMap=remember(labels){labels.orEmpty().associateBy{it.recordingId}}
    if(labelsFailed)Text(stringResource(R.string.home_recording_labels_failed),color=MaterialTheme.colorScheme.error)
    val filtered = remember(rows, query,labels) {
        if(labels==null)ArchiveCatalog.filter(rows,query)
        else RecordingLabels.filter(rows,labels,query)
    }
    if (canBatch && filtered.isNotEmpty()) {
        Button(enabled = !busy && filtered.size <= PendingAsrQueue.MAX_RECORDS,
            onClick = { onRequestBatch(filtered.map { it.id }) }) { Text(stringResource(R.string.archive_batch_transcribe,filtered.size)) }
    }
    confirmBatch?.let { ids ->
        DpDialog(onDismissRequest = { onDismissBatch() },
            title = { Text(stringResource(R.string.archive_batch_transcribe,ids.size)) },
            text = { Text(stringResource(R.string.archive_batch_confirm)) },
            confirmButton = { TextButton(onClick = { onConfirmBatch(ids) }) { Text(stringResource(R.string.archive_transcribe)) } },
            dismissButton = { TextButton(onClick = { onDismissBatch() }) { Text(stringResource(R.string.close)) } })
    }
    if (filtered.isEmpty()) Text(stringResource(R.string.archive_empty))
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(filtered, key = { it.id.toString() }) { record ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    val label=labelMap[record.id]?.takeIf{it.audioHash==record.sha256}
                    Text(label?.draft?.title?.takeIf{it.isNotBlank()}?:record.displayName, style = MaterialTheme.typography.bodyLarge)
                    if(label!=null){
                        if(label.draft.title.isNotBlank())Text(record.displayName,style=MaterialTheme.typography.bodySmall)
                        if(label.draft.tags.isNotEmpty())Text(label.draft.tags.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.archive_size,
                        android.text.format.Formatter.formatShortFileSize(context, record.byteCount),
                        DateFormat.getDateTimeInstance().format(Date(record.transcriptSortTimeMs))),
                        style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { onTranscript(record) }, enabled = !busy, modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.AutoMirrored.Filled.Article, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.archive_transcript))
                        }
                        IconButton(enabled = !busy, onClick = { onEditLabel(record) }) {
                            Icon(Icons.Default.Label, stringResource(R.string.home_recording_labels))
                        }
                        FilledIconButton(onClick = { onPlay(record) }, enabled = !busy) {
                            Icon(Icons.Default.PlayArrow, stringResource(R.string.archive_play))
                        }
                    }
                }
            }
        }
    }
}

/** Opening saved text never starts audio or runs recognition again. */
@Composable
internal fun TranscriptReader(modifier: Modifier, transcript: LocalTranscript, enabled: Boolean,
                              positionMs: Long?, onEdit: (Int) -> Unit, onTracking: (Boolean) -> Unit,
                              onListen: (Int, Int) -> Unit, onPlay: (Long) -> Unit) {
    if (transcript.segments.isEmpty()) {
        Text(stringResource(R.string.archive_no_speech))
        return
    }
    val viewport = remember(transcript) { ReaderViewport() }
    var reviewing by remember { mutableStateOf(false) }
    val timed = transcript.originalWordTimings.isNotEmpty()
    Row(Modifier.fillMaxWidth()) {
        if (!reviewing) {
            TextButton(enabled = enabled && !viewport.preparing, modifier = Modifier.weight(1f),
                onClick = viewport::toggle) {
                Text(stringResource(if (viewport.continuous) R.string.archive_by_passage else R.string.archive_continuous))
            }
        }
        if (timed) {
            TextButton(enabled = enabled && !viewport.preparing, modifier = Modifier.weight(1f),
                onClick = { reviewing = !reviewing }) {
                Text(stringResource(if (reviewing) R.string.archive_words_all else R.string.archive_words_review))
            }
        }
    }
    if (viewport.preparing) PrepareParagraphs(transcript, viewport)
    if (timed) {
        if (reviewing) {
            TranscriptWordReview(modifier, transcript, enabled, onPlay, onEdit, onListen)
            return
        }
        if (enabled && positionMs != null) DisposableEffect(onTracking) {
            onTracking(true)
            onDispose { onTracking(false) }
        }
    }
    val timeline = remember(transcript) { TranscriptPlaybackIndex(transcript) }
    val active = positionMs?.let { timeline.activeAt(it) }
    if (viewport.continuous) {
        val word = active?.let { transcript.wordsAt(it).wordAt(positionMs) }
        ContinuousTranscript(modifier, transcript, viewport, enabled, active, word, onPlay)
        return
    }
    LazyColumn(modifier, state = viewport.list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(transcript.segments.size) { index ->
            val segment = transcript.segments[index]
            Surface(onClick = { onPlay(segment.startMs) }, enabled = enabled,
                shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(),
                color = if (index == active) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Icon(Icons.Default.PlayArrow, stringResource(R.string.archive_play),
                            Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(archiveFormatTime(segment.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        SpeakerLabels.number(segment.speaker)?.let {
                            Text("  ·  " + stringResource(R.string.archive_speaker_number, it),
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    val word = if (index == active) transcript.wordsAt(index).wordAt(positionMs) else null
                    Text(spokenText(segment.text, word), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
