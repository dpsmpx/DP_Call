// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.util.UUID

@Composable
internal fun ArchiveQuestionDialog(report:ArchiveQuestionReport?,running:Boolean,failed:Boolean,
    onQuery:(String,String)->Unit,onClear:()->Unit,onCancel:()->Unit,onPlay:(UUID,Long)->Unit,onDismiss:()->Unit){
    var query by remember{mutableStateOf("")}
    var fileQuery by remember{mutableStateOf("")}
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!running)onDismiss()},title={Text(stringResource(R.string.archive_question_all))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.archive_question_notice),style=MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.archive_question_scope_limit,ArchiveQuestionSearch.MAX_RECORDS),style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(query,{query=it.take(RussianQuestionRetriever.MAX_QUERY);onClear()},enabled=!running,
                modifier=Modifier.fillMaxWidth(),label={Text(stringResource(R.string.archive_question_input))},maxLines=3)
            OutlinedTextField(fileQuery,{fileQuery=it.take(ArchiveQuestionSearch.MAX_FILE_QUERY);onClear()},enabled=!running,
                modifier=Modifier.fillMaxWidth(),label={Text(stringResource(R.string.archive_search_file_filter))},singleLine=true)
            if(running)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failed)Text(stringResource(R.string.archive_question_failed),color=MaterialTheme.colorScheme.error)
            report?.let{result->
                if(!result.usableQuery)Text(stringResource(R.string.archive_question_refine))
                else{
                    Text(stringResource(R.string.archive_question_records,result.visitedRecords,result.eligibleRecords,result.searchedRecords,result.missingTranscripts),style=MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.archive_question_segments,result.scannedSegments,result.skippedLong),style=MaterialTheme.typography.bodySmall)
                    if(result.metadataFailures>0||result.transcriptFailures>0)Text(stringResource(R.string.archive_search_partial,result.metadataFailures,result.transcriptFailures),color=MaterialTheme.colorScheme.error)
                    if(result.limited||result.skippedLong>0)Text(stringResource(R.string.archive_notes_limited),style=MaterialTheme.typography.bodySmall)
                    if(result.matches.isEmpty())Text(stringResource(R.string.archive_question_no_match))
                }
                LazyColumn(Modifier.heightIn(max=240.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    itemsIndexed(result.matches,key={index,_->index}){_,hit->
                        Column{
                            Text(hit.displayName,style=MaterialTheme.typography.titleSmall)
                            val match=hit.match
                            Text(stringResource(R.string.archive_question_coverage,match.matchedTerms,match.totalTerms,match.exactTerms),style=MaterialTheme.typography.labelMedium)
                            Text(match.evidence.quote)
                            TextButton(enabled=!running,onClick={onPlay(hit.recordingId,match.evidence.startMs)}){
                                Text(stringResource(R.string.archive_notes_play_at,match.evidence.startMs/1000))
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }},confirmButton={TextButton(enabled=!running&&query.isNotBlank(),onClick={onQuery(query,fileQuery)}){
            Text(stringResource(R.string.archive_question_find))
        }},dismissButton={TextButton(onClick=if(running)onCancel else onDismiss){
            Text(stringResource(if(running)R.string.archive_cancel else R.string.close))
        }})
}
