// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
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

@Composable
internal fun RelatedConversationsDialog(report:RelatedConversationReport?,running:Boolean,failed:Boolean,
    onSearch:(String)->Unit,onClear:()->Unit,onCancel:()->Unit,onPlay:(UUID,Long)->Unit,onOpen:(UUID)->Unit,onDismiss:()->Unit){
    var fileQuery by remember{mutableStateOf("")}
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!running)onDismiss()},title={Text(stringResource(R.string.archive_related_title))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.archive_related_notice),style=MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.archive_question_scope_limit,ArchiveQuestionSearch.MAX_RECORDS),style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(fileQuery,{fileQuery=it.take(ArchiveQuestionSearch.MAX_FILE_QUERY);onClear()},enabled=!running,
                modifier=Modifier.fillMaxWidth(),label={Text(stringResource(R.string.archive_search_file_filter))},singleLine=true)
            if(running)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failed)Text(stringResource(R.string.archive_question_failed),color=MaterialTheme.colorScheme.error)
            report?.let{result->
                Text(stringResource(R.string.archive_question_records,result.visitedRecords,result.eligibleRecords,result.searchedRecords,result.missingTranscripts),style=MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.archive_question_segments,result.scannedSegments,result.skippedLong),style=MaterialTheme.typography.bodySmall)
                if(result.metadataFailures>0||result.transcriptFailures>0)Text(stringResource(R.string.archive_search_partial,result.metadataFailures,result.transcriptFailures),color=MaterialTheme.colorScheme.error)
                if(result.limited||result.skippedLong>0)Text(stringResource(R.string.archive_notes_limited),style=MaterialTheme.typography.bodySmall)
                if(result.sourceTerms<RelatedConversationSearch.MIN_SHARED_TERMS)Text(stringResource(R.string.archive_related_short))
                else if(result.matches.isEmpty())Text(stringResource(R.string.archive_related_none))
                LazyColumn(Modifier.heightIn(max=300.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    items(result.matches,key={it.recordingId.toString()}){row->
                        var expanded by remember(row.recordingId){mutableStateOf(false)}
                        Column{
                            Text(row.displayName,style=MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.archive_related_overlap,row.sharedTerms,row.sourceTerms))
                            TextButton(enabled=!running,onClick={expanded=!expanded}){
                                Text(stringResource(if(expanded)R.string.close else R.string.archive_related_evidence))
                            }
                            if(expanded)for(pair in row.evidence){
                                Text(pair.term,style=MaterialTheme.typography.labelMedium)
                                Text(stringResource(R.string.archive_related_source),style=MaterialTheme.typography.labelSmall)
                                Text(pair.source.quote)
                                TextButton(enabled=!running,onClick={onPlay(result.sourceId,pair.source.startMs)}){
                                    Text(stringResource(R.string.archive_notes_play_at,pair.source.startMs/1000))
                                }
                                Text(stringResource(R.string.archive_related_candidate),style=MaterialTheme.typography.labelSmall)
                                Text(pair.candidate.quote)
                                TextButton(enabled=!running,onClick={onPlay(row.recordingId,pair.candidate.startMs)}){
                                    Text(stringResource(R.string.archive_notes_play_at,pair.candidate.startMs/1000))
                                }
                            }
                            TextButton(enabled=!running,onClick={onOpen(row.recordingId)}){
                                Text(stringResource(R.string.archive_transcript))
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }},confirmButton={TextButton(enabled=!running,onClick={onSearch(fileQuery)}){Text(stringResource(R.string.archive_find))}},
        dismissButton={TextButton(onClick=if(running)onCancel else onDismiss){
            Text(stringResource(if(running)R.string.archive_cancel else R.string.close))
        }})
}
