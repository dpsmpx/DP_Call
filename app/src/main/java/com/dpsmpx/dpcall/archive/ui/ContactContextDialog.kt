// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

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

private fun contextKindLabel(kind:NoteKind)=when(kind){
    NoteKind.KEYWORD->R.string.archive_notes_keywords
    NoteKind.PERSON->R.string.home_analysis_person
    NoteKind.ORGANIZATION->R.string.home_analysis_organization
    NoteKind.SUMMARY->R.string.archive_notes_summary
    NoteKind.DETAIL->R.string.home_analysis_outline
    NoteKind.DECISION->R.string.archive_notes_decisions
    NoteKind.PROMISE->R.string.archive_notes_promises
    NoteKind.REQUEST->R.string.archive_notes_requests
    NoteKind.QUESTION->R.string.archive_notes_questions
    NoteKind.DATE->R.string.archive_notes_dates
    NoteKind.AMOUNT->R.string.archive_notes_amounts
    NoteKind.ADDRESS->R.string.archive_notes_addresses
}

@Composable
internal fun ContactContextDialog(report:ContactContextReport?,failed:Boolean,busy:Boolean,
    onSource:(UUID)->Unit,onDismiss:()->Unit,onCancel:()->Unit){
    var kind by remember(report){mutableStateOf<NoteKind?>(null)}
    var menu by remember{mutableStateOf(false)}
    val filtered=remember(report,kind){report?.excerpts.orEmpty().filter{kind==null||it.note.kind==kind}}
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text(stringResource(R.string.home_contact_context_title))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.home_contact_context_notice),style=MaterialTheme.typography.bodySmall)
            if(report?.excerpts?.any{it.note.kind==NoteKind.PERSON||it.note.kind==NoteKind.ORGANIZATION}==true)
                Text(stringResource(R.string.home_analysis_entities_notice),style=MaterialTheme.typography.bodySmall)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failed)Text(stringResource(R.string.archive_io_error),color=MaterialTheme.colorScheme.error)
            report?.let{result->
                Text(stringResource(R.string.home_contact_context_coverage,result.eligibleRecords,result.visitedRecords,
                    result.searchedRecords,result.missingTranscripts,result.transcriptFailures,result.metadataFailures),
                    style=MaterialTheme.typography.bodySmall)
                if(result.peerUnavailable)Text(stringResource(R.string.home_contact_context_peer_unavailable),
                    color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                if(result.limited)Text(stringResource(R.string.home_contact_context_limits),style=MaterialTheme.typography.bodySmall)
                Box{
                    OutlinedButton(onClick={menu=true},enabled=!busy){
                        Text(stringResource(kind?.let(::contextKindLabel)?:R.string.phone_contacts_all))
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        DropdownMenuItem(text={Text(stringResource(R.string.phone_contacts_all))},onClick={kind=null;menu=false})
                        result.excerpts.map{it.note.kind}.distinct().forEach{option->
                            DropdownMenuItem(text={Text(stringResource(contextKindLabel(option)))},onClick={kind=option;menu=false})
                        }
                    }
                }
                if(filtered.isEmpty())Text(stringResource(R.string.home_contact_context_empty))
                LazyColumn(Modifier.heightIn(max=300.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    itemsIndexed(filtered,key={index,_->index}){_,excerpt->
                        Column{
                            Text(stringResource(contextKindLabel(excerpt.note.kind)),style=MaterialTheme.typography.labelMedium)
                            excerpt.note.keyword?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
                            Text(excerpt.note.evidence.quote)
                            Text(stringResource(R.string.home_contact_context_time,excerpt.displayName,excerpt.note.evidence.startMs/1000),
                                style=MaterialTheme.typography.bodySmall)
                            TextButton(enabled=!busy,onClick={onSource(excerpt.recordingId)}){
                                Text(stringResource(R.string.home_contact_context_source))
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }},
        confirmButton={TextButton(onClick=if(busy)onCancel else onDismiss){
            Text(stringResource(if(busy)R.string.archive_cancel else R.string.close))
        }})
}
