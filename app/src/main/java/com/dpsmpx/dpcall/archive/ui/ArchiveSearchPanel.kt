// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.text.DateFormat
import java.util.Date

@Composable
internal fun transcriptSortLabel(sort: TranscriptSort) = stringResource(when (sort) {
    TranscriptSort.RELEVANCE -> R.string.archive_search_relevance
    TranscriptSort.NEWEST -> R.string.archive_search_newest
    TranscriptSort.OLDEST -> R.string.archive_search_oldest
})

/** Only an explicit save persists form fields. Results and return position stay in memory. */
@Composable
internal fun ArchiveSearchPanel(
    modifier: Modifier,
    rows: List<ArchiveRecording>, hits: List<TranscriptHit>, busy: Boolean, searched: Boolean,
    searchMetadataFailures: Int, searchTranscriptFailures: Int,
    input:ArchiveSearchInput,position:ArchiveSearchPosition,onInput:(ArchiveSearchInput)->Unit,
    onSearch: (ArchiveSearchInput) -> Unit,onCancel:()->Unit,
    onOpen:(TranscriptHit,ArchiveSearchPosition)->Unit
) {
    val textQuery=input.query
    val fileQuery=input.fileQuery
    val phraseOnly=input.phraseOnly
    val speakerFilter=input.speaker
    // Construct directly rather than rememberLazyListState (which saves state in Bundle).
    val start = position.clamped(hits.size)
    val listState = remember(hits, start) { LazyListState(start.index, start.offset) }
    OutlinedTextField(textQuery,{ onInput(input.copy(query=it.take(512))) },Modifier.fillMaxWidth(),
        singleLine = true,enabled = !busy,label = { Text(stringResource(R.string.archive_text_search)) })
    OutlinedTextField(fileQuery,{ onInput(input.copy(fileQuery=it.take(256))) },Modifier.fillMaxWidth(),
        singleLine = true,enabled = !busy,label = { Text(stringResource(R.string.archive_search_file_filter)) })
    FilterChip(selected = phraseOnly,enabled = !busy,onClick = { onInput(input.copy(phraseOnly=!phraseOnly, wordPrefixes=false, fuzzyEdits=0)) },
        label = { Text(stringResource(R.string.archive_search_exact_phrase)) })
    FilterChip(selected = input.wordPrefixes, enabled = !busy,
        onClick = { onInput(input.copy(wordPrefixes = !input.wordPrefixes, phraseOnly = false, fuzzyEdits = 0)) },
        label = { Text(stringResource(R.string.archive_search_prefix)) })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (edits in 1..2) {
            val selected = input.fuzzyEdits == edits
            FilterChip(selected = selected, enabled = !busy, modifier = Modifier.weight(1f),
                onClick = { onInput(input.copy(phraseOnly = false, wordPrefixes = false,
                    fuzzyEdits = if (selected) 0 else edits)) },
                label = { Text(stringResource(if (edits == 1) R.string.archive_search_one_edit
                    else R.string.archive_search_two_edits)) })
        }
    }
    if (input.fuzzyEdits > 0) {
        Text(stringResource(R.string.archive_search_fuzzy_hint), style = MaterialTheme.typography.bodySmall)
    }
    if (input.wordPrefixes) {
        Text(stringResource(R.string.archive_search_prefix_hint), style = MaterialTheme.typography.bodySmall)
    }
    PrivateChoice(stringResource(R.string.archive_speaker_filter),speakerFilter,(-1..SpeakerLabels.MAX_SPEAKERS).toList(),
        { if(it==0) stringResource(R.string.archive_speaker_all) else if(it<0) stringResource(R.string.archive_speaker_unknown) else stringResource(R.string.archive_speaker_number,it) }) {
        if(!busy)onInput(input.copy(speaker=it))
    }
    PrivateChoice(stringResource(R.string.archive_search_sort), input.sort, TranscriptSort.entries,
        { transcriptSortLabel(it) }) { if (!busy) onInput(input.copy(sort = it)) }
    TranscriptDateFilter(input.dateRange, !busy) { onInput(input.copy(dateRange = it)) }
    val showDate = input.dateRange.active || input.sort != TranscriptSort.RELEVANCE
    if (showDate) {
        Text(stringResource(R.string.archive_search_date_hint), style = MaterialTheme.typography.bodySmall)
    }
    Button(onClick = { onSearch(input) },enabled = !busy && textQuery.isNotBlank()) {
        Text(stringResource(R.string.archive_find))
    }
    if(busy)TextButton(onClick=onCancel){Text(stringResource(R.string.cancel))}
    if(searched)Text(stringResource(R.string.home_search_result_count,hits.size),style=MaterialTheme.typography.bodySmall)
    if(searched&&(searchMetadataFailures>0||searchTranscriptFailures>0))Text(stringResource(R.string.archive_search_partial,searchMetadataFailures,searchTranscriptFailures),color=MaterialTheme.colorScheme.error)
    if (searched && hits.isEmpty()) Text(stringResource(R.string.archive_no_hits))
    if (hits.isEmpty()) return
    val byId = remember(rows,hits) { ArchiveCatalog.recordsForHits(rows,hits) }
    val highlights = remember(input) { TranscriptHighlights(input) }
    // A saved pixel offset can exceed the loading placeholder and skip the anchored row.
    // On return, measure that row with its actual preview from the first list layout.
    val anchor = hits[start.index]
    val restored = if (start.offset > 0 && anchor.text.length > TranscriptSnippet.MAX_LENGTH) {
        rememberTranscriptPreview(anchor, highlights) ?: return
    } else null
    LazyColumn(modifier,state=listState,verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(hits,key={index,_->index}) { index,hit ->
            val record = byId[hit.recordingId]
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text(record?.displayName.orEmpty(),style = MaterialTheme.typography.titleSmall)
                    if (record != null && showDate) {
                        val label = if (record.sourceModifiedAtMs != null) R.string.archive_search_modified
                            else R.string.archive_search_imported
                        Text(stringResource(label, DateFormat.getDateTimeInstance().format(Date(record.transcriptSortTimeMs))),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    SpeakerLabels.number(hit.speaker)?.let { Text(stringResource(R.string.archive_speaker_number,it),style=MaterialTheme.typography.bodySmall) }
                    TranscriptResultText(hit, highlights, if (index == start.index) restored else null)
                    TextButton(enabled = !busy && record != null,onClick = {
                        onOpen(hit,ArchiveSearchPosition(listState.firstVisibleItemIndex,listState.firstVisibleItemScrollOffset))
                    }) {
                        Text(archiveFormatTime(hit.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) + " · " + stringResource(R.string.home_search_open_source))
                    }
                }
            }
        }
    }
}
