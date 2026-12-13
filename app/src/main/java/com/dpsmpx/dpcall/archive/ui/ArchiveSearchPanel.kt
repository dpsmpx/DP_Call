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

/** Query and results remain composition-local; authorization and searches stay in Activity. */
@Composable
internal fun ColumnScope.ArchiveSearchPanel(
    rows: List<ArchiveRecording>, hits: List<TranscriptHit>, busy: Boolean, searched: Boolean,
    searchMetadataFailures: Int, searchTranscriptFailures: Int,
    onInvalidate: () -> Unit, onSearch: (String, Boolean, String, Int) -> Unit,
    onPlay: (ArchiveRecording, Long) -> Unit
) {
    var textQuery by remember { mutableStateOf("") }
    var fileQuery by remember { mutableStateOf("") }
    var phraseOnly by remember { mutableStateOf(false) }
    var speakerFilter by remember { mutableIntStateOf(0) }
    OutlinedTextField(textQuery,{ textQuery = it.take(512); onInvalidate() },Modifier.fillMaxWidth(),
        singleLine = true,enabled = !busy,label = { Text(stringResource(R.string.archive_text_search)) })
    OutlinedTextField(fileQuery,{ fileQuery = it.take(256); onInvalidate() },Modifier.fillMaxWidth(),
        singleLine = true,enabled = !busy,label = { Text(stringResource(R.string.archive_search_file_filter)) })
    FilterChip(selected = phraseOnly,enabled = !busy,onClick = { phraseOnly = !phraseOnly; onInvalidate() },
        label = { Text(stringResource(R.string.archive_search_exact_phrase)) })
    PrivateChoice(stringResource(R.string.archive_speaker_filter),speakerFilter,(-1..SpeakerLabels.MAX_SPEAKERS).toList(),
        { if(it==0) stringResource(R.string.archive_speaker_all) else if(it<0) stringResource(R.string.archive_speaker_unknown) else stringResource(R.string.archive_speaker_number,it) }) {
        if(!busy){speakerFilter=it;onInvalidate()}
    }
    Button(onClick = { onSearch(textQuery,phraseOnly,fileQuery,speakerFilter) },enabled = !busy && textQuery.isNotBlank()) {
        Text(stringResource(R.string.archive_find))
    }
    if(searched&&(searchMetadataFailures>0||searchTranscriptFailures>0))Text(stringResource(R.string.archive_search_partial,searchMetadataFailures,searchTranscriptFailures),color=MaterialTheme.colorScheme.error)
    if (searched && hits.isEmpty()) Text(stringResource(R.string.archive_no_hits))
    val byId = remember(rows,hits) { ArchiveCatalog.recordsForHits(rows,hits) }
    LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(hits) { hit ->
            val record = byId[hit.recordingId]
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text(record?.displayName.orEmpty(),style = MaterialTheme.typography.titleSmall)
                    SpeakerLabels.number(hit.speaker)?.let { Text(stringResource(R.string.archive_speaker_number,it),style=MaterialTheme.typography.bodySmall) }
                    Text(hit.text)
                    TextButton(enabled = !busy && record != null,onClick = { record?.let { onPlay(it,hit.startMs) } }) {
                        Text(archiveFormatTime(hit.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) + " · " + stringResource(R.string.archive_play))
                    }
                }
            }
        }
    }
}
