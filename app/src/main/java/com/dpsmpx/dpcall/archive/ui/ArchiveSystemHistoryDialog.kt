// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
    canScan:()->Boolean,onScan:()->Unit,onImport:(SystemHistoryImportPlan)->Unit,
    onDiscardPreview:()->Unit,onUnified:()->Unit,onLinks:(SystemCallEntry)->Unit,onRedial:(SystemCallEntry)->Unit,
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
    var excluded by remember(preview){mutableStateOf(emptySet<SystemCallKey>())}
    var confirm by remember(preview,systemHistory){mutableStateOf<SystemHistoryImportPlan?>(null)}
    val visible=remember(source,query,kind,privateOnly,linkedOnly,preview,historyDirectory,historyLinkCounts){
        historyDirectory.filter(source,query,kind,privateOnly,
            linkedOnly&&preview==null,historyLinkCounts)
    }
    val selectedVisible=remember(visible,excluded){visible.filter{SystemCallHistory.key(it) !in excluded}}
    val selectedAll=remember(source,excluded){source.filter{SystemCallHistory.key(it) !in excluded}}
    fun prepare(rows:List<SystemCallEntry>){
        confirm=SystemHistoryImportPlan.createOrNull(systemHistory,preview?.entries.orEmpty(),rows)
    }
    linksContent()
    if(unifiedHistory&&preview==null){
        unifiedContent()
        return
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!busy){onDismiss()}},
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
                    Text(stringResource(R.string.home_system_selected_count,selectedAll.size,source.size,selectedVisible.size),
                        style=MaterialTheme.typography.bodySmall)
                    ActionFlow {
                        TextButton(enabled=!busy&&visible.isNotEmpty(),onClick={
                            excluded=excluded-visible.map(SystemCallHistory::key).toSet()
                        }){Text(stringResource(R.string.home_system_select_visible))}
                        TextButton(enabled=!busy&&visible.isNotEmpty(),onClick={
                            excluded=excluded+visible.map(SystemCallHistory::key)
                        }){Text(stringResource(R.string.home_system_clear_visible))}
                    }
                    TextButton(enabled=!busy&&selectedAll.isNotEmpty(),onClick={prepare(selectedAll)}){
                        Text(stringResource(R.string.home_system_import_selected,selectedAll.size))
                    }
                    if(selectedVisible.isNotEmpty()&&selectedVisible.size<selectedAll.size){
                        TextButton(enabled=!busy,onClick={prepare(selectedVisible)}){
                            Text(stringResource(R.string.system_history_save_filtered,selectedVisible.size))
                        }
                    }
                    if(selectedAll.isNotEmpty()&&SystemHistoryImportPlan.createOrNull(systemHistory,source,selectedAll)==null)
                        Text(stringResource(R.string.home_system_import_capacity),color=MaterialTheme.colorScheme.error)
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
                        val key=SystemCallHistory.key(entry)
                        Column(Modifier.fillMaxWidth().then(if(preview!=null)Modifier.toggleable(
                            value=key !in excluded,enabled=!busy,role=Role.Checkbox,onValueChange={checked->
                                excluded=if(checked)excluded-key else excluded+key
                            })else Modifier).padding(vertical=4.dp)){
                            if(preview!=null)Checkbox(checked=key !in excluded,onCheckedChange=null,enabled=!busy)
                            historyDirectory.name(entry)?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
                            Text(entry.number?:stringResource(R.string.managed_call_private))
                            Text(DateFormat.getDateTimeInstance().format(Date(entry.startedAtMs)),style=MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.system_history_row,stringResource(systemHistoryKindLabel(entry.kind)),entry.durationSec),style=MaterialTheme.typography.bodySmall)
                            if(preview==null){
                                if(HistoryRedial.number(entry)!=null){
                                    TextButton(enabled=!busy,onClick={onRedial(entry)}){
                                        Text(stringResource(R.string.home_history_redial_system))
                                    }
                                }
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
    confirm?.let{plan->
        DpDialog(onDismissRequest={confirm=null},title={Text(stringResource(R.string.home_system_confirm_title))},
            text={Text(stringResource(R.string.home_system_confirm,plan.selected.size,plan.added,plan.existingCount))},
            confirmButton={TextButton(enabled=!busy,onClick={confirm=null;onImport(plan)}){
                Text(stringResource(R.string.home_system_confirm_title))
            }},
            dismissButton={TextButton(onClick={confirm=null}){Text(stringResource(R.string.archive_cancel))}})
    }
}
