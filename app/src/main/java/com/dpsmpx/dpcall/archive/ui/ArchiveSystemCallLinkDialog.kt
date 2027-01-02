// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.util.UUID
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import java.text.DateFormat
import java.util.Date

@Composable internal fun ArchiveSystemCallLinkDialog(
    entry:SystemCallEntry,historyLinks:List<CallRecordingAssociation>,rows:List<ArchiveRecording>,
    historyLinkCandidates:List<ArchiveRecording>,historyDirectory:SystemHistoryDirectory,busy:Boolean,
    onPlayback:(ArchiveRecording)->Unit,onLink:(UUID)->Unit,onUnlink:(UUID)->Unit,
    onDismiss:()->Unit,onCancel:()->Unit
){
    val key=SystemCallHistory.key(entry)
    val linked=remember(historyLinks,key){CallRecordingAssociations.forCall(historyLinks,key)}
    val recordsById=remember(rows){rows.associateBy{it.id}}
    var query by remember(key){mutableStateOf("")}
    val candidates=remember(historyLinkCandidates,query){
        historyLinkCandidates.filter{query.isBlank()||it.displayName.contains(query.trim(),ignoreCase=true)}
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!busy)onDismiss()},
        title={Text(stringResource(R.string.system_history_link_title))},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                historyDirectory.name(entry)?.let{Text(it,style=MaterialTheme.typography.titleMedium)}
                Text(entry.number?:stringResource(R.string.managed_call_private))
                Text(DateFormat.getDateTimeInstance().format(Date(entry.startedAtMs)),style=MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.system_history_linked,linked.size))
                LazyColumn(Modifier.heightIn(max=140.dp)){
                    items(linked,key={it.recordingId.toString()}){link->
                        val record=recordsById[link.recordingId]
                        Column(Modifier.fillMaxWidth()){
                            Text(record?.displayName?:stringResource(R.string.system_history_missing_recording),maxLines=2)
                            ActionFlow {
                                if(record!=null)TextButton(enabled=!busy,onClick={onPlayback(record)}){Text(stringResource(R.string.system_history_open_recording))}
                                TextButton(enabled=!busy,onClick={onUnlink(link.recordingId)}){
                                    Text(stringResource(R.string.system_history_unlink))
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(query,{query=it.take(128)},singleLine=true,
                    label={Text(stringResource(R.string.system_history_link_search))},modifier=Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max=180.dp)){
                    items(candidates,key={it.id.toString()}){record->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            Text(record.displayName,modifier=Modifier.weight(1f),maxLines=2)
                            TextButton(enabled=!busy,onClick={onLink(record.id)}){
                                Text(stringResource(R.string.system_history_link))
                            }
                        }
                    }
                }
                if(candidates.isEmpty())Text(stringResource(R.string.system_history_link_none))
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton={TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.close))}},
        dismissButton={if(busy)TextButton(onClick=onCancel){Text(stringResource(R.string.archive_cancel))}})
}

