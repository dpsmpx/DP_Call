// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*

@Composable
internal fun ArchiveModeSelector(
    recordingsSelected: Boolean, searchSelected: Boolean, tasksSelected: Boolean, busy: Boolean,
    onRecordings: () -> Unit, onSearch: () -> Unit, onTasks: () -> Unit
) {
    ActionFlow {
        FilterChip(selected = recordingsSelected, enabled = !busy,
            onClick = onRecordings,
            label = { Text(stringResource(R.string.archive_recordings)) })
        FilterChip(selected = searchSelected, enabled = !busy,
            onClick = onSearch,
            label = { Text(stringResource(R.string.ui_search)) })
        FilterChip(selected = tasksSelected,enabled = !busy,onClick = onTasks,label = { Text(stringResource(R.string.archive_tasks)) })
    }
}

/** Presentation only: all source access, persistence and consent handling stay with Activity. */
@Composable
internal fun ArchiveImportPanel(
    busy: Boolean, storageUsage: ArchiveStorageUsage?, storageThresholds: ArchiveStorageThresholds,
    contactScoped: Boolean, hasFolder: Boolean, catalogFailures: Int,
    autoImportOnUnlock: Boolean, confirmAutoImport: Boolean, scanning: Boolean,
    preview: List<AudioSource>?, importing: Boolean, progress: BatchProgress?, recordCount: Int,
    onStorage: () -> Unit, onHistory: () -> Unit, onPending: () -> Unit,
    onChooseFolder: () -> Unit, onScan: () -> Unit, onAutoImport: (Boolean) -> Unit,
    onConfirmAutoImport: () -> Unit, onDismissAutoImport: () -> Unit,
    onCancel: () -> Unit, onImport: () -> Unit
) {
    Text(stringResource(R.string.archive_hint), style = MaterialTheme.typography.bodySmall)
    storageUsage?.let{usage->
        val warning=storageThresholds.evaluate(usage)
        if(warning.archiveHigh)Text(stringResource(R.string.storage_warning_archive_high),color=MaterialTheme.colorScheme.error)
        if(warning.freeLow)Text(stringResource(R.string.storage_warning_free_low),color=MaterialTheme.colorScheme.error)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onChooseFolder, enabled = !busy, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.archive_choose_folder))
        }
        Button(onClick = onScan, enabled = !busy && hasFolder && catalogFailures==0, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.archive_scan))
        }
    }
    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
        Checkbox(checked=autoImportOnUnlock,enabled=!busy&&hasFolder&&catalogFailures==0,onCheckedChange=onAutoImport)
        Text(stringResource(R.string.archive_auto_import))
    }
    if(confirmAutoImport)DpDialog(onDismissRequest={onDismissAutoImport()},
        title={Text(stringResource(R.string.archive_auto_import))},
        text={Text(stringResource(R.string.archive_auto_import_consent))},
        confirmButton={TextButton(enabled=!busy&&hasFolder,onClick={
            onConfirmAutoImport()
        }){Text(stringResource(R.string.archive_task_save))}},
        dismissButton={TextButton(onClick={onDismissAutoImport()}){Text(stringResource(R.string.close))}})
    if(scanning)OutlinedButton(onClick={onCancel()}){Text(stringResource(R.string.archive_cancel))}
    preview?.let { files ->
        Text(stringResource(R.string.archive_preview, files.size))
        if (importing) OutlinedButton(onClick = { onCancel() }) { Text(stringResource(R.string.archive_cancel)) }
        else Button(onClick = onImport, enabled = !busy && catalogFailures==0 && files.isNotEmpty()) { Text(stringResource(R.string.archive_import)) }
    }
    progress?.let { p ->
        LinearProgressIndicator(progress = { if (p.total == 0) 0f else p.processed.toFloat()/p.total }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.archive_progress, p.processed,p.total,p.added,p.duplicates,p.rejected,p.failed))
    }
    ActionFlow {
        OutlinedButton(onClick=onStorage,enabled=!busy){Text(stringResource(R.string.storage_warning_title))}
        OutlinedButton(onClick=onHistory,enabled=!busy){Text(stringResource(if(contactScoped)R.string.contact_history_title else R.string.unified_history_title))}
        OutlinedButton(onClick=onPending,enabled=!busy) { Text(stringResource(R.string.pending_recordings_title)) }
    }
    Text(stringResource(R.string.archive_count, recordCount), style = MaterialTheme.typography.titleSmall)
}
