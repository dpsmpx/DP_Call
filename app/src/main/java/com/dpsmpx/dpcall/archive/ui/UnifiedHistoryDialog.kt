// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.util.CodeValidator
import java.text.DateFormat
import java.util.Date

private fun sourceLabel(source:HistorySource)=when(source){
    HistorySource.ALL->R.string.phone_contacts_all
    HistorySource.P2P->R.string.directory_p2p
    HistorySource.SYSTEM->R.string.unified_history_system
}
private fun typeLabel(type:HistoryType)=when(type){
    HistoryType.ALL->R.string.system_history_all_kinds
    HistoryType.INCOMING->R.string.system_history_incoming
    HistoryType.OUTGOING->R.string.system_history_outgoing
    HistoryType.MISSED->R.string.system_history_missed
    HistoryType.REJECTED->R.string.system_history_rejected
    HistoryType.NOT_CONNECTED->R.string.log_not_connected
    HistoryType.BLOCKED->R.string.system_history_blocked
    HistoryType.ELSEWHERE->R.string.system_history_elsewhere
    HistoryType.OTHER->R.string.sim_audio_unknown
}
@Composable
internal fun UnifiedHistoryDialog(system:List<SystemCallEntry>,peers:List<PeerHistoryEntry>,
    directory:SystemHistoryDirectory,links:Map<SystemCallKey,Int>,peerUnavailable:Boolean,
    contactsUnavailable:Boolean,busy:Boolean,scope:HistoryContactScope?,records:List<ArchiveRecording>,peerArchivedCount:Int,peerSaveFailed:Boolean,onSavePeers:()->Unit,protectedRows:List<PeerHistoryEntry>,recentRows:List<PeerHistoryEntry>?,autoArchive:Boolean,onAutoArchive:(Boolean)->Unit,
    onTopics:suspend (CommunicationWindow)->CommunicationTopicReport,
    onRemoveProtected:(List<PeerHistoryEntry>,Set<Int>)->Unit,onRemoveRecent:(List<PeerHistoryEntry>,Set<Int>)->Unit,onPeerPlayback:(ArchiveRecording)->Unit,
    onPeerTranscript:(ArchiveRecording)->Unit,onClearScope:()->Unit,onManage:()->Unit,onLinks:(SystemCallEntry)->Unit,onSystemRedial:(SystemCallEntry)->Unit,
    onPeerRedial:(PeerHistoryEntry)->Unit,onContactContext:()->Unit,onPrivateNotes:()->Unit,onContactQuestion:()->Unit,onDismiss:()->Unit,initialSource:HistorySource=HistorySource.ALL){
    var managePeers by remember{mutableStateOf(false)}
    var showStats by remember{mutableStateOf(false)}
    var query by remember{mutableStateOf("")}
    var source by remember(initialSource){mutableStateOf(initialSource)}
    var type by remember{mutableStateOf(HistoryType.ALL)}
    var linkedOnly by remember{mutableStateOf(false)}
    var sourceMenu by remember{mutableStateOf(false)}
    var typeMenu by remember{mutableStateOf(false)}
    val peerRecordings=remember(peers,records){PeerRecordingIndex(peers,records)}
    val timeline=remember(system,peers,directory,links,peerRecordings){UnifiedCallHistory(system,peers,directory,links,peerRecordings)}
    val visible=remember(timeline,source,type,query,linkedOnly,scope){timeline.filter(source,type,query,linkedOnly,scope)}
    val historyScroll = remember { ScrollState(0) }
    if(managePeers){
        ProtectedPeerHistoryDialog(protectedRows,recentRows,autoArchive,busy,peerSaveFailed,onAutoArchive,onRemoveProtected,onRemoveRecent){managePeers=false}
        return
    }
    if(showStats){
        CommunicationStatisticsDialog(visible,peerRecordings,peerUnavailable,contactsUnavailable,onTopics){showStats=false}
        return
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest=onDismiss,title={Text(stringResource(if(scope!=null)R.string.contact_history_title else R.string.unified_history_title))},
        text={
            Column(Modifier.verticalScroll(historyScroll),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(stringResource(R.string.unified_history_notice),style=MaterialTheme.typography.bodySmall)
                if(scope!=null){
                    Text(stringResource(R.string.contact_history_scope_hint),style=MaterialTheme.typography.bodySmall)
                    TextButton(enabled=!busy,onClick=onContactContext){Text(stringResource(R.string.home_contact_context_title))}
                    TextButton(enabled=!busy,onClick=onContactQuestion){Text(stringResource(R.string.home_contact_question_title))}
                    TextButton(enabled=!busy,onClick=onPrivateNotes){Text(stringResource(R.string.home_private_notes_title))}
                    TextButton(enabled=!busy,onClick=onClearScope){Text(stringResource(R.string.contact_history_show_all))}
                }
                Text(stringResource(R.string.peer_history_archived_count,peerArchivedCount,ArchivedPeerHistory.MAX_ENTRIES),style=MaterialTheme.typography.bodySmall)
                recentRows?.let{Text(stringResource(R.string.peer_history_recent_count,it.size,ArchivedPeerHistory.MAX_RECENT),style=MaterialTheme.typography.bodySmall)}
                TextButton(enabled=!busy&&!peerUnavailable,onClick=onSavePeers){Text(stringResource(R.string.peer_history_save_recent))}
                TextButton(enabled=!busy,onClick={managePeers=true}){Text(stringResource(R.string.peer_history_manage))}
                if(peerSaveFailed)Text(stringResource(R.string.peer_history_save_failed),color=MaterialTheme.colorScheme.error)
                if(peerUnavailable)Text(stringResource(R.string.unified_history_peer_error),color=MaterialTheme.colorScheme.error)
                if(contactsUnavailable)Text(stringResource(R.string.system_history_contacts_unavailable),style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(query,{query=it.take(80)},enabled=!busy,singleLine=true,modifier=Modifier.fillMaxWidth(),
                    label={Text(stringResource(R.string.unified_history_search))})
                Box{
                    OutlinedButton(enabled=!busy,onClick={sourceMenu=true}){Text(stringResource(sourceLabel(source)))}
                    DropdownMenu(expanded=sourceMenu,onDismissRequest={sourceMenu=false}){
                        HistorySource.values().forEach{item->
                            DropdownMenuItem(text={Text(stringResource(sourceLabel(item)))},onClick={
                                source=item;sourceMenu=false
                            })
                        }
                    }
                }
                Box{
                    OutlinedButton(enabled=!busy,onClick={typeMenu=true}){Text(stringResource(typeLabel(type)))}
                    DropdownMenu(expanded=typeMenu,onDismissRequest={typeMenu=false}){
                        HistoryType.values().forEach{item->
                            DropdownMenuItem(text={Text(stringResource(typeLabel(item)))},onClick={type=item;typeMenu=false})
                        }
                    }
                }
                Row{
                    Checkbox(checked=linkedOnly,onCheckedChange={linkedOnly=it},enabled=!busy)
                    Text(stringResource(R.string.unified_history_recordings_only),modifier=Modifier.padding(top=10.dp))
                }
                Text(stringResource(R.string.system_history_count,visible.size))
                TextButton(enabled=!busy,onClick={showStats=true}){Text(stringResource(R.string.archive_stats_title))}
                if(visible.isEmpty())Text(stringResource(R.string.system_history_no_matches))
                LazyColumn(Modifier.heightIn(max=260.dp)){
                    items(visible,key={it.key}){row->
                        Column(Modifier.fillMaxWidth().padding(vertical=6.dp)){
                            when(row){
                                is UnifiedHistoryRow.System->{
                                    Text(stringResource(R.string.unified_history_system),style=MaterialTheme.typography.labelMedium)
                                    row.name?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
                                    Text(row.entry.number?:stringResource(R.string.managed_call_private))
                                    Text(stringResource(R.string.system_history_row,stringResource(systemHistoryKindLabel(row.entry.kind)),row.entry.durationSec))
                                    if(HistoryRedial.number(row.entry)!=null){
                                        TextButton(enabled=!busy,onClick={onSystemRedial(row.entry)}){
                                            Text(stringResource(R.string.home_history_redial_system))
                                        }
                                    }
                                    TextButton(enabled=!busy,onClick={onLinks(row.entry)}){
                                        Text(if(row.links>0)stringResource(R.string.system_history_linked,row.links)
                                            else stringResource(R.string.system_history_link_recording))
                                    }
                                }
                                is UnifiedHistoryRow.Peer->{
                                    val entry=row.entry
                                    Text(stringResource(R.string.directory_p2p),style=MaterialTheme.typography.labelMedium)
                                    Text(entry.name.ifBlank{entry.code},style=MaterialTheme.typography.titleSmall)
                                    Text(entry.code,style=MaterialTheme.typography.bodySmall)
                                    Text(stringResource(if(entry.incoming)R.string.system_history_incoming else R.string.system_history_outgoing))
                                    val outcome=when(entry.outcome){
                                        PeerHistoryOutcome.ANSWERED->R.string.unified_history_answered
                                        PeerHistoryOutcome.MISSED->R.string.log_missed
                                        PeerHistoryOutcome.DECLINED->R.string.log_declined
                                        PeerHistoryOutcome.NOT_CONNECTED->R.string.log_not_connected
                                    }
                                    Text(stringResource(R.string.system_history_row,stringResource(outcome),entry.durationSec))
                                    if(HistoryRedial.peerCode(entry,CodeValidator::isValid)!=null){
                                        TextButton(enabled=!busy,onClick={onPeerRedial(entry)}){
                                            Text(stringResource(R.string.home_history_redial_peer))
                                        }
                                    }
                                    val matched=peerRecordings.recordings(entry)
                                    if(matched.isNotEmpty())Text(stringResource(R.string.system_history_linked,matched.size),style=MaterialTheme.typography.bodySmall)
                                    for(record in matched){
                                        Text(stringResource(if(record.p2pOrigin?.direction==PcmDirection.LOCAL)R.string.peer_history_local else R.string.peer_history_remote),style=MaterialTheme.typography.labelMedium)
                                        TextButton(enabled=!busy,onClick={onPeerPlayback(record)}){Text(stringResource(R.string.system_history_open_recording))}
                                        TextButton(enabled=!busy,onClick={onPeerTranscript(record)}){Text(stringResource(R.string.peer_history_transcript))}
                                    }
                                }
                            }
                            Text(DateFormat.getDateTimeInstance().format(Date(row.startedAtMs)),style=MaterialTheme.typography.bodySmall)
                            HorizontalDivider()
                        }
                    }
                }
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton={TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.close))}},
        dismissButton={TextButton(enabled=!busy,onClick=onManage){Text(stringResource(R.string.system_history_title))}})
}
