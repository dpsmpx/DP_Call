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

@Composable
internal fun ConversationComparisonDialog(first:ArchiveRecording,records:List<ArchiveRecording>,
    report:ConversationComparison?,running:Boolean,failed:Boolean,onCompare:(ArchiveRecording)->Unit,
    onClear:()->Unit,onCancel:()->Unit,onDismiss:()->Unit){
    var query by remember{mutableStateOf("")}
    var selected by remember{mutableStateOf<ArchiveRecording?>(null)}
    val candidates=remember(first,records,query){
        ArchiveCatalog.filter(records.groupBy{it.id}.values.mapNotNull{it.singleOrNull()}.filter{it.id!=first.id},query)
            .sortedWith(compareByDescending<ArchiveRecording>{it.importedAtMs}.thenBy{it.id})
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!running)onDismiss()},title={Text(stringResource(R.string.home_compare_title))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(first.displayName,style=MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.home_compare_notice),style=MaterialTheme.typography.bodySmall)
            if(running)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failed)Text(stringResource(R.string.archive_question_failed),color=MaterialTheme.colorScheme.error)
            val result=report
            if(result==null){
                Text(stringResource(R.string.home_compare_pick))
                OutlinedTextField(query,{query=it.take(256);selected=null;onClear()},enabled=!running,
                    modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text(stringResource(R.string.archive_search_file_filter))})
                Text(stringResource(R.string.home_compare_candidates,minOf(candidates.size,ConversationComparison.MAX_PICKER),candidates.size),
                    style=MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.heightIn(max=240.dp)){
                    items(candidates.take(ConversationComparison.MAX_PICKER),key={it.id.toString()}){row->
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            RadioButton(selected==row,onClick={selected=row;onClear()},enabled=!running)
                            Text(row.displayName,modifier=Modifier.weight(1f))
                        }
                    }
                }
            }else{
                Text(result.second.displayName,style=MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.home_compare_coverage,result.first.displayName,result.firstScanned,result.firstTotal,result.firstSkipped),
                    style=MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.home_compare_coverage,result.second.displayName,result.secondScanned,result.secondTotal,result.secondSkipped),
                    style=MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.home_compare_counts,result.shared,result.firstOnly,result.secondOnly))
                if(result.limited)Text(stringResource(R.string.home_contact_context_limits),style=MaterialTheme.typography.bodySmall)
                if(result.terms.isEmpty())Text(stringResource(R.string.home_compare_empty))
                LazyColumn(Modifier.heightIn(max=280.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    items(result.terms,key={it.term}){term->
                        Column{
                            Text(term.term,style=MaterialTheme.typography.titleSmall)
                            Text(stringResource(when{
                                term.first!=null&&term.second!=null->R.string.home_compare_shared
                                term.first!=null->R.string.home_compare_left
                                else->R.string.home_compare_right
                            }),style=MaterialTheme.typography.labelMedium)
                            term.first?.let{q->
                                Text(stringResource(R.string.home_contact_context_time,result.first.displayName,q.startMs/1000),
                                    style=MaterialTheme.typography.labelSmall)
                                Text(q.quote)
                            }
                            term.second?.let{q->
                                Text(stringResource(R.string.home_contact_context_time,result.second.displayName,q.startMs/1000),
                                    style=MaterialTheme.typography.labelSmall)
                                Text(q.quote)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }},
        confirmButton={
            if(report!=null)TextButton(enabled=!running,onClick={selected=null;onClear()}){
                Text(stringResource(R.string.home_compare_choose_another))
            }else TextButton(enabled=!running&&selected!=null&&selected in candidates.take(ConversationComparison.MAX_PICKER),
                onClick={selected?.let(onCompare)}){Text(stringResource(R.string.home_compare_title))}
        },
        dismissButton={TextButton(onClick=if(running)onCancel else onDismiss){
            Text(stringResource(if(running)R.string.archive_cancel else R.string.close))
        }})
}
