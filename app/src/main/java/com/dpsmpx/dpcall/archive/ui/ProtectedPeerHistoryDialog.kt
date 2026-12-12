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
import java.text.DateFormat
import java.util.Date

/** Protected ledger only. The recent journal and audio are not modified here. */
@Composable
internal fun ProtectedPeerHistoryDialog(rows:List<PeerHistoryEntry>,autoArchive:Boolean,busy:Boolean,failed:Boolean,
    onAutoArchive:(Boolean)->Unit,onRemove:(List<PeerHistoryEntry>,Set<Int>)->Unit,onDismiss:()->Unit){
    var selected by remember(rows){mutableStateOf(emptySet<Int>())}
    var confirmDelete by remember(rows){mutableStateOf(false)}
    var confirmAuto by remember{mutableStateOf(false)}
    var ageMenu by remember{mutableStateOf(false)}
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text(stringResource(R.string.peer_history_manage))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.peer_history_retention_notice),style=MaterialTheme.typography.bodySmall)
            Row{
                Checkbox(checked=autoArchive,enabled=!busy,onCheckedChange={if(it)confirmAuto=true else onAutoArchive(false)})
                Text(stringResource(R.string.peer_history_auto_archive),modifier=Modifier.padding(top=10.dp))
            }
            Text(stringResource(R.string.peer_history_archived_count,rows.size,ArchivedPeerHistory.MAX_ENTRIES))
            if(failed)Text(stringResource(R.string.peer_history_save_failed),color=MaterialTheme.colorScheme.error)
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
            Row{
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
    if(confirmAuto)AlertDialog(onDismissRequest={confirmAuto=false},title={Text(stringResource(R.string.peer_history_auto_archive))},
        text={Text(stringResource(R.string.peer_history_auto_consent))},
        confirmButton={TextButton(enabled=!busy,onClick={confirmAuto=false;onAutoArchive(true)}){
            Text(stringResource(R.string.peer_history_enable))
        }},dismissButton={TextButton(onClick={confirmAuto=false}){Text(stringResource(R.string.archive_cancel))}})
    if(confirmDelete)AlertDialog(onDismissRequest={confirmDelete=false},title={Text(stringResource(R.string.peer_history_remove_selected))},
        text={Text(stringResource(R.string.peer_history_remove_confirm,selected.size))},
        confirmButton={TextButton(enabled=!busy&&selected.isNotEmpty(),onClick={
            confirmDelete=false;onRemove(rows,selected)
        }){Text(stringResource(R.string.peer_history_remove_selected))}},
        dismissButton={TextButton(onClick={confirmDelete=false}){Text(stringResource(R.string.archive_cancel))}})
}
