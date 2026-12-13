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
import com.dpsmpx.dpcall.telephony.SystemCallLogScan
import java.text.DateFormat
import java.util.Date

internal fun systemHistoryKindLabel(kind:SystemCallKind)=when(kind){
    SystemCallKind.INCOMING->R.string.system_history_incoming
    SystemCallKind.OUTGOING->R.string.system_history_outgoing
    SystemCallKind.MISSED->R.string.system_history_missed
    SystemCallKind.REJECTED->R.string.system_history_rejected
    SystemCallKind.BLOCKED->R.string.system_history_blocked
    SystemCallKind.ANSWERED_ELSEWHERE->R.string.system_history_elsewhere
    SystemCallKind.OTHER->R.string.sim_audio_unknown
}

@Composable internal fun ArchiveSystemHistoryDialog(
    historyPreview:SystemCallLogScan?,systemHistory:List<SystemCallEntry>,
    historyDirectory:SystemHistoryDirectory,historyLinkCounts:Map<SystemCallKey,Int>,
    unifiedHistory:Boolean,historyContactsUnavailable:Boolean,historyAdded:Int?,busy:Boolean,
    canScan:()->Boolean,onScan:()->Unit,onImport:(List<SystemCallEntry>?)->Unit,
    onDiscardPreview:()->Unit,onUnified:()->Unit,onLinks:(SystemCallEntry)->Unit,
    onDismiss:()->Unit,onCancel:()->Unit,
    linksContent:@Composable ()->Unit,unifiedContent:@Composable ()->Unit
){
    var query by remember{mutableStateOf("")}
    var kind by remember{mutableStateOf<SystemCallKind?>(null)}
    var privateOnly by remember{mutableStateOf(false)}
    var showKinds by remember{mutableStateOf(false)}
    var linkedOnly by remember{mutableStateOf(false)}
    val preview=historyPreview
    val source=preview?.entries?:systemHistory
    val visible=remember(source,query,kind,privateOnly,linkedOnly,preview,historyDirectory,historyLinkCounts){
        historyDirectory.filter(source,query,kind,privateOnly,
            linkedOnly&&preview==null,historyLinkCounts)
    }
    linksContent()
    if(unifiedHistory&&preview==null){
        unifiedContent()
        return
    }
    AlertDialog(onDismissRequest={if(!busy){onDismiss()}},
        title={Text(stringResource(R.string.system_history_title))},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(stringResource(R.string.system_history_notice),style=MaterialTheme.typography.bodySmall)
                if(preview==null)TextButton(enabled=!busy,onClick={onUnified()}){Text(stringResource(R.string.unified_history_title))}
                if(historyContactsUnavailable)Text(stringResource(R.string.system_history_contacts_unavailable),style=MaterialTheme.typography.bodySmall)
                historyAdded?.let{Text(stringResource(R.string.system_history_added,it))}
                if(preview!=null){
                    Text(stringResource(R.string.system_history_preview,preview.entries.size,preview.skipped))
                    if(preview.truncated)Text(stringResource(R.string.system_history_truncated))
                    TextButton(enabled=!busy&&preview.entries.isNotEmpty(),onClick={onImport(null)}){
                        Text(stringResource(R.string.system_history_save))
                    }
                    if(visible.isNotEmpty()&&visible.size<source.size){
                        TextButton(enabled=!busy,onClick={onImport(visible)}){
                            Text(stringResource(R.string.system_history_save_filtered,visible.size))
                        }
                    }
                    TextButton(enabled=!busy,onClick={onDiscardPreview()}){Text(stringResource(R.string.archive_cancel))}
                }else if(canScan()){
                    TextButton(enabled=!busy,onClick=onScan){Text(stringResource(R.string.system_history_scan))}
                }
                OutlinedTextField(query,{query=it.take(80)},singleLine=true,
                    label={Text(stringResource(R.string.system_history_contact_search))},modifier=Modifier.fillMaxWidth())
                Box{
                    OutlinedButton(enabled=!busy,onClick={showKinds=true}){
                        Text(stringResource(kind?.let(::systemHistoryKindLabel)?:R.string.system_history_all_kinds))
                    }
                    DropdownMenu(expanded=showKinds,onDismissRequest={showKinds=false}){
                        DropdownMenuItem(text={Text(stringResource(R.string.system_history_all_kinds))},
                            onClick={kind=null;showKinds=false})
                        SystemCallKind.values().forEach{item->
                            DropdownMenuItem(text={Text(stringResource(systemHistoryKindLabel(item)))},
                                onClick={kind=item;showKinds=false})
                        }
                    }
                }
                Row{
                    Checkbox(checked=privateOnly,onCheckedChange={privateOnly=it},enabled=!busy)
                    Text(stringResource(R.string.system_history_private_only),modifier=Modifier.padding(top=12.dp))
                }
                if(preview==null)Row{
                    Checkbox(checked=linkedOnly,onCheckedChange={linkedOnly=it},enabled=!busy)
                    Text(stringResource(R.string.system_history_linked_only),modifier=Modifier.padding(top=12.dp))
                }
                Text(stringResource(R.string.system_history_count,visible.size))
                if(visible.isEmpty())Text(stringResource(R.string.system_history_no_matches))
                LazyColumn(Modifier.heightIn(max=260.dp)){
                    items(visible,key={"${it.providerId}:${it.startedAtMs}"}){entry->
                        Column(Modifier.fillMaxWidth().padding(vertical=4.dp)){
                            historyDirectory.name(entry)?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
                            Text(entry.number?:stringResource(R.string.managed_call_private))
                            Text(DateFormat.getDateTimeInstance().format(Date(entry.startedAtMs)),style=MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.system_history_row,stringResource(systemHistoryKindLabel(entry.kind)),entry.durationSec),style=MaterialTheme.typography.bodySmall)
                            if(preview==null){
                                val count=historyLinkCounts[SystemCallHistory.key(entry)]?:0
                                TextButton(enabled=!busy,onClick={onLinks(entry)}){
                                    Text(if(count>0)stringResource(R.string.system_history_linked,count)
                                        else stringResource(R.string.system_history_link_recording))
                                }
                            }
                        }
                    }
                }
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton={TextButton(enabled=!busy,onClick={onDismiss()}){Text(stringResource(R.string.close))}},
        dismissButton={if(busy)TextButton(onClick={onCancel()}){Text(stringResource(R.string.archive_cancel))}})
}
