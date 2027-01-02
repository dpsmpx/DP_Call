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

@Composable internal fun ArchivePendingRecordingsDialog(
    busy:Boolean,pendingStorage:PendingStorage?,interruptedRecordings:Int,recoveryResult:PendingRecovery?,
    pendingImportResult:Int?,pendingImportInfo:PcmJournalInfo?,pendingRecordingIds:List<UUID>,
    onRecover:()->Unit,onImport:(UUID,PcmDirection?)->Unit,onDismiss:()->Unit,onCancel:()->Unit
) {
    DpDialog(
        bodyScrolls = true,
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.pending_recordings_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.pending_recordings_hint))
                pendingStorage?.let{
                    val mib=1024.0*1024.0
                    Text(stringResource(R.string.pending_storage_usage,it.completedBytes/mib,it.interruptedBytes/mib,it.freeBytes/mib))
                }
                if (interruptedRecordings > 0) {
                    Text(stringResource(R.string.pending_recordings_interrupted,interruptedRecordings))
                    TextButton(enabled=!busy,onClick=onRecover){Text(stringResource(R.string.pending_recover))}
                }
                recoveryResult?.let{Text(stringResource(R.string.pending_recovery_result,it.recovered,it.retained))}
                pendingImportResult?.let { Text(stringResource(it)) }
                pendingImportInfo?.let {
                    Text(stringResource(R.string.pending_recording_summary,it.durationMs/1000,it.localFrames,it.remoteFrames,it.droppedFrames))
                }
                if (pendingRecordingIds.isEmpty()) Text(stringResource(R.string.pending_recordings_empty))
                LazyColumn(Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(pendingRecordingIds,key={it.toString()}) { id ->
                        Column {
                            Text(id.toString(),style=MaterialTheme.typography.bodySmall)
                            ActionFlow {
                                TextButton(enabled=!busy,onClick={onImport(id,PcmDirection.LOCAL)}) {
                                    Text(stringResource(R.string.pending_recording_local))
                                }
                                TextButton(enabled=!busy,onClick={onImport(id,PcmDirection.REMOTE)}) {
                                    Text(stringResource(R.string.pending_recording_remote))
                                }
                            }
                            TextButton(enabled=!busy,onClick={onImport(id,null)}){
                                Text(stringResource(R.string.pending_recording_both))
                            }
                        }
                    }
                }
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(onClick=onCancel) { Text(stringResource(R.string.archive_cancel)) }
                }
            }
        },
        confirmButton = { TextButton(enabled=!busy,onClick={onDismiss()}) { Text(stringResource(R.string.close)) } }
    )
}

