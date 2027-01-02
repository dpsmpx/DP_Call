// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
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
import java.text.DateFormat
import java.util.Date

/** Two independently committed stores; selection never crosses store boundaries. */
@Composable
internal fun ProtectedPeerHistoryDialog(protectedRows:List<PeerHistoryEntry>,recentRows:List<PeerHistoryEntry>?,autoArchive:Boolean,busy:Boolean,failed:Boolean,
    onAutoArchive:(Boolean)->Unit,onRemove:(List<PeerHistoryEntry>,Set<Int>)->Unit,onRemoveRecent:(List<PeerHistoryEntry>,Set<Int>)->Unit,onDismiss:()->Unit){
    var recentMode by remember{mutableStateOf(false)}
    val rows=if(recentMode)recentRows.orEmpty() else protectedRows
    var selected by remember(recentMode,rows){mutableStateOf(emptySet<Int>())}
    var confirmDelete by remember(recentMode,rows){mutableStateOf(false)}
    var confirmAuto by remember{mutableStateOf(false)}
    var ageMenu by remember{mutableStateOf(false)}
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!busy)onDismiss()},title={Text(stringResource(R.string.peer_history_manage))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                FilterChip(selected=!recentMode,enabled=!busy,onClick={recentMode=false},label={Text(stringResource(R.string.peer_history_protected_tab))})
                FilterChip(selected=recentMode,enabled=!busy&&recentRows!=null,onClick={recentMode=true},label={Text(stringResource(R.string.peer_history_recent_tab))})
            }
            Text(stringResource(if(recentMode)R.string.peer_history_recent_notice else R.string.peer_history_retention_notice),style=MaterialTheme.typography.bodySmall)
            if(!recentMode)Row{
                Checkbox(checked=autoArchive,enabled=!busy,onCheckedChange={if(it)confirmAuto=true else onAutoArchive(false)})
                Text(stringResource(R.string.peer_history_auto_archive),modifier=Modifier.padding(top=10.dp))
            }
            Text(stringResource(if(recentMode)R.string.peer_history_recent_count else R.string.peer_history_archived_count,rows.size,if(recentMode)ArchivedPeerHistory.MAX_RECENT else ArchivedPeerHistory.MAX_ENTRIES))
            if(failed)Text(stringResource(if(recentMode)R.string.peer_history_recent_changed else R.string.peer_history_save_failed),color=MaterialTheme.colorScheme.error)
            Box{
                OutlinedButton(enabled=!busy&&rows.isNotEmpty(),onClick={ageMenu=true}){
                    Text(stringResource(R.string.peer_history_select_older))
                }
                DropdownMenu(expanded=ageMenu,onDismissRequest={ageMenu=false}){
                    PeerHistoryRetention.DAY_OPTIONS.forEach{days->
                        DropdownMenuItem(text={Text(stringResource(R.string.peer_history_days,days))},onClick={
                            selected=PeerHistoryRetention.olderThan(rows,days,System.currentTimeMillis());ageMenu=false
                        })
                    }
                }
            }
            ActionFlow {
                TextButton(enabled=!busy&&rows.isNotEmpty(),onClick={selected=rows.indices.toSet()}){
                    Text(stringResource(R.string.peer_history_select_all))
                }
                TextButton(enabled=!busy&&selected.isNotEmpty(),onClick={selected=emptySet()}){
                    Text(stringResource(R.string.peer_history_select_none))
                }
            }
            Text(stringResource(R.string.peer_history_selected,selected.size))
            LazyColumn(Modifier.heightIn(max=220.dp)){
                itemsIndexed(rows,key={index,_->index}){index,row->
                    Row(Modifier.fillMaxWidth()){
                        Checkbox(checked=index in selected,enabled=!busy,onCheckedChange={
                            selected=if(it)selected+index else selected-index
                        })
                        Column(Modifier.weight(1f).padding(vertical=4.dp)){
                            Text(row.name.ifBlank{row.code},style=MaterialTheme.typography.titleSmall)
                            Text(DateFormat.getDateTimeInstance().format(Date(row.startedAtMs)),style=MaterialTheme.typography.bodySmall)
                            Text(row.code,style=MaterialTheme.typography.bodySmall,maxLines=2)
                        }
                    }
                }
            }
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        }},
        confirmButton={TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.close))}},
        dismissButton={TextButton(enabled=!busy&&selected.isNotEmpty(),onClick={confirmDelete=true}){
            Text(stringResource(R.string.peer_history_remove_selected))
        }})
    if(confirmAuto)DpDialog(onDismissRequest={confirmAuto=false},title={Text(stringResource(R.string.peer_history_auto_archive))},
        text={Text(stringResource(R.string.peer_history_auto_consent))},
        confirmButton={TextButton(enabled=!busy,onClick={confirmAuto=false;onAutoArchive(true)}){
            Text(stringResource(R.string.peer_history_enable))
        }},dismissButton={TextButton(onClick={confirmAuto=false}){Text(stringResource(R.string.archive_cancel))}})
    if(confirmDelete)DpDialog(onDismissRequest={confirmDelete=false},title={Text(stringResource(R.string.peer_history_remove_selected))},
        text={Text(stringResource(if(recentMode)R.string.peer_history_recent_remove_confirm else R.string.peer_history_remove_confirm,selected.size))},
        confirmButton={TextButton(enabled=!busy&&selected.isNotEmpty(),onClick={
            confirmDelete=false;if(recentMode)onRemoveRecent(rows,selected)else onRemove(rows,selected)
        }){Text(stringResource(R.string.peer_history_remove_selected))}},
        dismissButton={TextButton(onClick={confirmDelete=false}){Text(stringResource(R.string.archive_cancel))}})
}
