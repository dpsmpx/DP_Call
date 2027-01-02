// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.LocalTranscript
import com.dpsmpx.dpcall.archive.SpeakerLabels
import com.dpsmpx.dpcall.archive.TranscriptSegment

/** Seek by time rather than row number: denoising can merge and split utterances. */
internal fun versionPosition(rows: List<TranscriptSegment>, time: Long): Int {
    var low = 0
    var high = rows.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (rows[mid].startMs < time) low = mid + 1 else high = mid
    }
    if (low == 0 || (low < rows.size && rows[low].startMs == time)) return low
    val before = rows[low - 1]
    return if (low == rows.size || before.endMs > time || time - before.startMs <= rows[low].startMs - time)
        low - 1 else low
}

@Composable
internal fun TranscriptVersionDialog(
    current: LocalTranscript, candidate: LocalTranscript, restoring: Boolean, unchanged: Boolean,
    displacesPrevious: Boolean, busy: Boolean, accept: () -> Unit, keep: () -> Unit
) {
    var showCandidate by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    val shown = if (showCandidate) candidate else current
    var list by remember { mutableStateOf(LazyListState()) }
    val allowed = !unchanged && (restoring || candidate.segments.isNotEmpty())
    fun switch(toCandidate: Boolean) {
        if (showCandidate == toCandidate) return
        // Row zero is a scrollable summary, so large text leaves room for the transcript.
        val time = shown.segments.getOrNull(list.firstVisibleItemIndex - 1)?.startMs
        val target = if (toCandidate) candidate else current
        val index = if (time == null || target.segments.isEmpty()) 0 else 1 + versionPosition(target.segments, time)
        list = LazyListState(index)
        showCandidate = toCandidate
    }
    val action = stringResource(if (restoring) R.string.archive_version_restore else R.string.archive_version_accept)
    val secure = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)
    Dialog(onDismissRequest = { if (!busy) keep() }, properties = secure) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!showCandidate, { switch(false) },
                        label = { Text(stringResource(R.string.archive_version_current)) }, modifier = Modifier.weight(1f))
                    FilterChip(showCandidate, { switch(true) }, label = {
                        Text(stringResource(if (restoring) R.string.archive_version_previous else R.string.archive_version_new))
                    }, modifier = Modifier.weight(1f))
                }
                val notice = when {
                    unchanged -> R.string.archive_version_same
                    !allowed -> R.string.archive_version_empty
                    restoring -> R.string.archive_version_swap
                    else -> R.string.archive_version_hint
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.archive_version_counts, shown.segments.size, shown.originalTexts.size),
                                style = MaterialTheme.typography.labelMedium)
                            Text(stringResource(notice), style = MaterialTheme.typography.bodySmall)
                            HorizontalDivider()
                        }
                    }
                    if (shown.segments.isEmpty()) item { Text(stringResource(R.string.archive_no_speech)) }
                    items(shown.segments.size) { i ->
                        val row = shown.segments[i]
                        Column {
                            val time = archiveFormatTime(row.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                            val speaker = SpeakerLabels.number(row.speaker)
                            Text(if (speaker == null) time else time + " · " +
                                stringResource(R.string.archive_speaker_number, speaker),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            if (i in shown.originalTexts) Text(stringResource(R.string.archive_text_corrected),
                                style = MaterialTheme.typography.labelSmall)
                            Text(row.text)
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (allowed) Button(enabled = !busy, modifier = Modifier.fillMaxWidth(),
                    onClick = { if (displacesPrevious) confirm = true else accept() }) { Text(action) }
                TextButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = keep) {
                    Text(stringResource(R.string.archive_version_keep))
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, properties = secure,
        title = { Text(action) },
        text = { Text(stringResource(R.string.archive_version_overwrite)) },
        confirmButton = { TextButton(enabled = !busy, onClick = { confirm = false; accept() }) { Text(action) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } })
}
