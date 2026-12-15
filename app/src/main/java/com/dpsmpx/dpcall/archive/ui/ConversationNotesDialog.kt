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

private fun noteLabel(kind:NoteKind)=when(kind){
    NoteKind.SUMMARY->R.string.archive_notes_summary
    NoteKind.DECISION->R.string.archive_notes_decisions
    NoteKind.PROMISE->R.string.archive_notes_promises
    NoteKind.REQUEST->R.string.archive_notes_requests
    NoteKind.QUESTION->R.string.archive_notes_questions
    NoteKind.DATE->R.string.archive_notes_dates
    NoteKind.AMOUNT->R.string.archive_notes_amounts
    NoteKind.ADDRESS->R.string.archive_notes_addresses
    NoteKind.KEYWORD->R.string.archive_notes_keywords
}

@Composable
internal fun ConversationNotesDialog(report:ConversationNotes?,running:Boolean,sourceChanged:Boolean,
    onAnalyze:(ConversationAnalysisTemplate)->Unit,onClear:()->Unit,onOpen:(ConversationNote)->Unit,
    onCancel:()->Unit,onDismiss:()->Unit){
    var selected by remember{mutableStateOf(ConversationAnalysisTemplate.ALL.kinds)}
    var kind by remember(report){mutableStateOf<NoteKind?>(null)}
    var menu by remember{mutableStateOf(false)}
    fun select(kinds:Set<NoteKind>){selected=kinds;onClear()}
    val filtered=remember(report,kind){report?.notes.orEmpty().filter{kind==null||it.kind==kind}}
    AlertDialog(onDismissRequest={if(!running)onDismiss()},title={Text(stringResource(R.string.archive_notes_title))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.archive_notes_notice),style=MaterialTheme.typography.bodySmall)
            if(running)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(sourceChanged)Text(stringResource(R.string.home_search_source_changed),color=MaterialTheme.colorScheme.error)
            if(report==null){
                Text(stringResource(R.string.home_analysis_template_hint),style=MaterialTheme.typography.bodySmall)
                TextButton(enabled=!running,onClick={select(ConversationAnalysisTemplate.ALL.kinds)}){
                    Text(stringResource(R.string.home_analysis_all))
                }
                TextButton(enabled=!running,onClick={select(ConversationAnalysisTemplate.COMMITMENTS.kinds)}){
                    Text(stringResource(R.string.home_analysis_commitments))
                }
                TextButton(enabled=!running,onClick={select(ConversationAnalysisTemplate.DETAILS.kinds)}){
                    Text(stringResource(R.string.home_analysis_details))
                }
                LazyColumn(Modifier.heightIn(max=230.dp)){
                    items(NoteKind.entries.size){index->
                        val item=NoteKind.entries[index]
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            Checkbox(checked=item in selected,enabled=!running,onCheckedChange={checked->
                                select(if(checked)selected+item else selected-item)
                            })
                            Text(stringResource(noteLabel(item)))
                        }
                    }
                }
            }else{
                Text(stringResource(R.string.archive_notes_coverage,report.scannedSegments,report.totalSegments,report.skippedLong),style=MaterialTheme.typography.bodySmall)
                if(report.limited||report.skippedLong>0)Text(stringResource(R.string.archive_notes_limited),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                Box{
                    OutlinedButton(enabled=!running,onClick={menu=true}){
                        Text(stringResource(kind?.let(::noteLabel)?:R.string.home_analysis_all))
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        DropdownMenuItem(text={Text(stringResource(R.string.home_analysis_all))},onClick={kind=null;menu=false})
                        selected.sortedBy{it.ordinal}.forEach{item->
                            DropdownMenuItem(text={Text(stringResource(noteLabel(item))+" ("+report.notes.count{it.kind==item}+")")},
                                onClick={kind=item;menu=false})
                        }
                    }
                }
                if(filtered.isEmpty())Text(stringResource(R.string.archive_notes_empty))
                LazyColumn(Modifier.heightIn(max=300.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    itemsIndexed(filtered,key={index,_->index}){_,note->
                        Column{
                            Text(stringResource(noteLabel(note.kind)),style=MaterialTheme.typography.labelMedium)
                            note.keyword?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
                            Text(note.evidence.quote)
                            TextButton(enabled=!running,onClick={onOpen(note)}){
                                Text(stringResource(R.string.archive_notes_play_at,note.evidence.startMs/1000))
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }},
        confirmButton={
            if(report!=null)TextButton(enabled=!running,onClick=onClear){Text(stringResource(R.string.home_analysis_change))}
            else TextButton(enabled=!running&&selected.isNotEmpty(),onClick={onAnalyze(ConversationAnalysisTemplate(selected))}){
                Text(stringResource(R.string.archive_find))
            }
        },dismissButton={TextButton(onClick=if(running)onCancel else onDismiss){
            Text(stringResource(if(running)R.string.archive_cancel else R.string.close))
        }})
}
