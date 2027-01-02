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

@Composable
internal fun ContactQuestionDialog(report:ContactQuestionReport?,failed:Boolean,sourceChanged:Boolean,running:Boolean,
    onQuery:(String,String)->Unit,onClear:()->Unit,onSource:(ArchiveQuestionMatch)->Unit,
    onDismiss:()->Unit,onCancel:()->Unit){
    // No rememberSaveable: query and excerpts belong to the authenticated foreground session.
    var query by remember{mutableStateOf("")}
    var fileQuery by remember{mutableStateOf("")}
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!running)onDismiss()},title={Text(stringResource(R.string.home_contact_question_title))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.home_contact_question_notice),style=MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.archive_question_scope_limit,ArchiveQuestionSearch.MAX_RECORDS),style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(query,{query=it.take(RussianQuestionRetriever.MAX_QUERY);onClear()},enabled=!running,
                modifier=Modifier.fillMaxWidth(),label={Text(stringResource(R.string.archive_question_input))},maxLines=3)
            OutlinedTextField(fileQuery,{fileQuery=it.take(ArchiveQuestionSearch.MAX_FILE_QUERY);onClear()},enabled=!running,
                modifier=Modifier.fillMaxWidth(),label={Text(stringResource(R.string.archive_search_file_filter))},singleLine=true)
            if(running)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failed)Text(stringResource(R.string.archive_question_failed),color=MaterialTheme.colorScheme.error)
            if(sourceChanged)Text(stringResource(R.string.home_contact_question_source_changed),color=MaterialTheme.colorScheme.error)
            report?.let{contact->
                if(contact.peerUnavailable)Text(stringResource(R.string.home_contact_context_peer_unavailable),
                    color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                val result=contact.result
                if(!result.usableQuery)Text(stringResource(R.string.archive_question_refine))
                else{
                    Text(stringResource(R.string.archive_question_records,result.visitedRecords,result.eligibleRecords,
                        result.searchedRecords,result.missingTranscripts),style=MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.archive_question_segments,result.scannedSegments,result.skippedLong),
                        style=MaterialTheme.typography.bodySmall)
                    if(result.metadataFailures>0||result.transcriptFailures>0)
                        Text(stringResource(R.string.archive_search_partial,result.metadataFailures,result.transcriptFailures),
                            color=MaterialTheme.colorScheme.error)
                    if(result.limited||result.skippedLong>0)Text(stringResource(R.string.archive_notes_limited),
                        style=MaterialTheme.typography.bodySmall)
                    if(result.matches.isEmpty())Text(stringResource(R.string.archive_question_no_match))
                }
                LazyColumn(Modifier.heightIn(max=240.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    itemsIndexed(result.matches,key={index,_->index}){_,hit->
                        Column{
                            val match=hit.match
                            Text(stringResource(R.string.home_contact_context_time,hit.displayName,match.evidence.startMs/1000),
                                style=MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.archive_question_coverage,match.matchedTerms,match.totalTerms,match.exactTerms),
                                style=MaterialTheme.typography.labelMedium)
                            Text(match.evidence.quote)
                            TextButton(enabled=!running,onClick={onSource(hit)}){
                                Text(stringResource(R.string.home_contact_context_source))
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }},
        confirmButton={TextButton(enabled=!running&&query.isNotBlank(),onClick={onQuery(query,fileQuery)}){
            Text(stringResource(R.string.archive_question_find))
        }},dismissButton={TextButton(onClick=if(running)onCancel else onDismiss){
            Text(stringResource(if(running)R.string.archive_cancel else R.string.close))
        }})
}
