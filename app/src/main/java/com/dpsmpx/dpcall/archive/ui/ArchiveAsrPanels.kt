// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*

@Composable
internal fun ArchiveAsrStatus(
    mode: AutoAsrPolicy.Mode, autoPowerBlock: AutoAsrPolicy.PowerBlock?,
    catalogFailures: Int, asrQueueUnavailable: Boolean, busy: Boolean, onRetry: () -> Unit
) {
    if(mode!=AutoAsrPolicy.Mode.MANUAL)autoPowerBlock?.let{reason->
        Text(stringResource(when(reason){
            AutoAsrPolicy.PowerBlock.CHARGING->R.string.archive_auto_asr_wait_charging
            AutoAsrPolicy.PowerBlock.BATTERY->R.string.archive_auto_asr_wait_battery
            AutoAsrPolicy.PowerBlock.POWER_SAVER->R.string.archive_auto_asr_wait_saver
            AutoAsrPolicy.PowerBlock.THERMAL->R.string.archive_auto_asr_wait_thermal
            AutoAsrPolicy.PowerBlock.UNKNOWN->R.string.archive_auto_asr_wait_unknown
        }),style=MaterialTheme.typography.bodySmall)
    }
    if(catalogFailures>0){
        Text(stringResource(R.string.archive_catalog_partial,catalogFailures),color=MaterialTheme.colorScheme.error)
    }else if(asrQueueUnavailable){
        Text(stringResource(R.string.archive_asr_queue_unavailable),color=MaterialTheme.colorScheme.error)
        TextButton(enabled=!busy,onClick=onRetry){Text(stringResource(R.string.archive_asr_queue_retry))}
    }
}

@Composable
internal fun ArchiveAsrDiagnosticDialog(
    busy: Boolean, diagnosticProgress: Int, asrDiagnostic: ArchiveAsrDiagnostic?,
    catalogFailures: Int, asrQueueUnavailable: Boolean,
    onDismiss: () -> Unit, onRequestQuarantine: () -> Unit,
    onFullDiagnostic: () -> Unit, onCancel: () -> Unit
) {
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!busy)onDismiss()},
        title={Text(stringResource(R.string.archive_asr_diagnostic))},
        text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())){
            if(busy)LinearProgressIndicator(progress={diagnosticProgress/100f},modifier=Modifier.fillMaxWidth())
            asrDiagnostic?.let{report->
                Text(stringResource(R.string.archive_asr_diagnostic_records,report.records))
                if(report.metadataFailures>0)Text(stringResource(R.string.archive_catalog_partial,report.metadataFailures),color=MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.archive_asr_diagnostic_transcripts,report.transcripts,report.transcriptFailures))
                Text(stringResource(R.string.archive_asr_diagnostic_intents,report.intents,report.intentFailures))
                Text(stringResource(when(report.queueState){
                    ArchiveAsrDiagnostic.QueueState.ABSENT->R.string.archive_asr_diag_absent
                    ArchiveAsrDiagnostic.QueueState.VALID->R.string.archive_asr_diag_valid
                    ArchiveAsrDiagnostic.QueueState.UNAVAILABLE->R.string.archive_asr_queue_unavailable
                }))
                if(report.fullAudio)Text(stringResource(R.string.archive_asr_diagnostic_audio,report.audioVerified,report.audioFailures))
                else Text(stringResource(R.string.archive_asr_diag_audio_unchecked))
                if(catalogFailures==0&&asrQueueUnavailable&&report.queueState==ArchiveAsrDiagnostic.QueueState.UNAVAILABLE)
                    TextButton(enabled=!busy,onClick={onRequestQuarantine()}){Text(stringResource(R.string.archive_asr_quarantine))}
            }
            TextButton(enabled=!busy,onClick={onFullDiagnostic()}){Text(stringResource(R.string.archive_asr_diagnostic_full))}
        }},
        confirmButton={TextButton(enabled=!busy,onClick={onDismiss()}){Text(stringResource(R.string.close))}},
        dismissButton={if(busy)TextButton(onClick={onCancel()}){Text(stringResource(R.string.archive_cancel))}})
}

@Composable
internal fun ArchiveAsrQuarantineDialog(busy: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    DpDialog(onDismissRequest={onDismiss()},
        title={Text(stringResource(R.string.archive_asr_quarantine))},
        text={Text(stringResource(R.string.archive_asr_quarantine_consent))},
        confirmButton={TextButton(enabled=!busy,onClick={onConfirm()}){Text(stringResource(R.string.archive_asr_quarantine))}},
        dismissButton={TextButton(onClick={onDismiss()}){Text(stringResource(R.string.close))}})
}

@Composable
internal fun ArchiveAutoAsrSettingsDialog(
    autoAsr: AutoAsrPolicy, busy: Boolean, asrReminderEnabled: Boolean,
    onMode: (AutoAsrPolicy.Mode) -> Unit, onHourDelta: (Int) -> Unit,
    onCharging: (Boolean) -> Unit, onReminder: (Boolean) -> Unit,
    onBattery: (Int) -> Unit, onDismiss: () -> Unit, onClose: () -> Unit
) {
    DpDialog(
        bodyScrolls = true, onDismissRequest={onDismiss()},
        title={Text(stringResource(R.string.archive_auto_asr_settings))},
        text={Column(Modifier.verticalScroll(rememberScrollState())){
            Text(stringResource(R.string.archive_auto_asr_notice))
            for(mode in AutoAsrPolicy.Mode.entries)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                RadioButton(selected=autoAsr.mode==mode,enabled=!busy,onClick={onMode(mode)})
                Text(stringResource(when(mode){
                    AutoAsrPolicy.Mode.MANUAL->R.string.archive_auto_asr_manual
                    AutoAsrPolicy.Mode.AFTER_IMPORT->R.string.archive_auto_asr_after
                    AutoAsrPolicy.Mode.SCHEDULED->R.string.archive_auto_asr_scheduled
                }))
            }
            if(autoAsr.mode==AutoAsrPolicy.Mode.SCHEDULED)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                TextButton(enabled=!busy,onClick={onHourDelta(-1)}){Text("−")}
                Text(stringResource(R.string.archive_auto_asr_hour,autoAsr.hour))
                TextButton(enabled=!busy,onClick={onHourDelta(1)}){Text("+")}
            }
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                Checkbox(checked=autoAsr.chargingOnly,enabled=!busy,onCheckedChange={onCharging(it)})
                Text(stringResource(R.string.archive_auto_asr_charging))
            }
            if(autoAsr.mode==AutoAsrPolicy.Mode.SCHEDULED){
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Checkbox(checked=asrReminderEnabled,enabled=!busy,onCheckedChange=onReminder)
                    Text(stringResource(R.string.archive_asr_schedule_reminder))
                }
                Text(stringResource(R.string.archive_asr_schedule_reminder_note),style=MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.archive_auto_asr_min_battery))
            ActionFlow {
                for(value in AutoAsrPolicy.BATTERY_OPTIONS)FilterChip(
                    selected=autoAsr.minimumBattery==value,enabled=!busy,
                    onClick={onBattery(value)},
                    label={Text("$value%")})
            }
        }},
        confirmButton={TextButton(onClick={onClose()}){Text(stringResource(R.string.close))}})
}

@Composable
internal fun ArchiveAsrQueuePanel(
    q: PendingAsrQueue, rows: List<ArchiveRecording>, busy: Boolean,
    onResume: () -> Unit, onSkip: (PendingAsrQueue) -> Unit,
    onClear: () -> Unit, onBackground: (PendingAsrQueue) -> Unit
) {
        Text(stringResource(R.string.archive_queue_progress,q.completed,q.ids.size))
        Text(stringResource(R.string.archive_queue_counts,q.recognized,q.existing,q.skipped,q.unclassified))
        q.currentId?.let{id->
        val queueNames=remember(rows){rows.associateBy{it.id}}
            Text(stringResource(R.string.archive_queue_current,queueNames[id]?.displayName
                ?:stringResource(R.string.archive_queue_missing)), maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        LinearProgressIndicator(progress = { q.completed.toFloat()/q.ids.size }, modifier = Modifier.fillMaxWidth())
        if (!busy) ActionFlow {
            TextButton(onClick = { onResume() }) { Text(stringResource(R.string.archive_queue_resume)) }
            TextButton(enabled=q.remaining>0,onClick = { onSkip(q) }) { Text(stringResource(R.string.archive_queue_skip)) }
            TextButton(onClick = { onClear() }) { Text(stringResource(R.string.archive_queue_clear)) }
        }
        if(!busy&&q.remaining>0)OutlinedButton(onClick={onBackground(q)}){
            Text(stringResource(R.string.archive_asr_background_start))
        }
}
