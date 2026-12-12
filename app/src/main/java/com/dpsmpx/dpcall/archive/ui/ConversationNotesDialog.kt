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
internal fun ConversationNotesDialog(report:ConversationNotes,onPlay:(Long)->Unit,onDismiss:()->Unit){
    var kind by remember(report){mutableStateOf(NoteKind.SUMMARY)}
    var menu by remember{mutableStateOf(false)}
    val filtered=remember(report,kind){report.notes.filter{it.kind==kind}}
    AlertDialog(onDismissRequest=onDismiss,title={Text(stringResource(R.string.archive_notes_title))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.archive_notes_notice),style=MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.archive_notes_coverage,report.scannedSegments,report.totalSegments,report.skippedLong),style=MaterialTheme.typography.bodySmall)
            if(report.limited)Text(stringResource(R.string.archive_notes_limited),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            Box{
                OutlinedButton(onClick={menu=true}){Text(stringResource(noteLabel(kind)))}
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                    NoteKind.entries.forEach{item->
                        DropdownMenuItem(text={Text(stringResource(noteLabel(item))+" ("+report.notes.count{it.kind==item}+")")},onClick={kind=item;menu=false})
                    }
                }
            }
            if(filtered.isEmpty())Text(stringResource(R.string.archive_notes_empty))
            LazyColumn(Modifier.heightIn(max=300.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                itemsIndexed(filtered,key={index,_->index}){_,note->
                    Column{
                        note.keyword?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
                        Text(note.evidence.quote)
                        TextButton(onClick={onPlay(note.evidence.startMs)}){
                            Text(stringResource(R.string.archive_notes_play_at,note.evidence.startMs/1000))
                        }
                        HorizontalDivider()
                    }
                }
            }
        }},confirmButton={TextButton(onClick=onDismiss){Text(stringResource(R.string.close))}})
}
