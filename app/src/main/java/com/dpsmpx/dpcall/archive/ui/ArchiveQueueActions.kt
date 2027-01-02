// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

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
internal fun ArchiveBackgroundAsrConfirmation(busy: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
        DpDialog(onDismissRequest={onDismiss()},
            title={Text(stringResource(R.string.archive_asr_background_start))},
            text={Text(stringResource(R.string.archive_asr_background_consent))},
            confirmButton={TextButton(enabled=!busy,onClick={onConfirm()}){
                Text(stringResource(R.string.archive_asr_background_start))
            }},
            dismissButton={TextButton(onClick={onDismiss()}){Text(stringResource(R.string.close))}})
}

@Composable
internal fun ArchiveFinishedQueue(q: PendingAsrQueue, onDismiss: () -> Unit) {
        Text(stringResource(R.string.archive_queue_finished))
        Text(stringResource(R.string.archive_queue_counts,q.recognized,q.existing,q.skipped,q.unclassified))
        TextButton(onClick={onDismiss()}){Text(stringResource(R.string.close))}
}

@Composable
internal fun ArchiveSkipQueueConfirmation(busy: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
        DpDialog(onDismissRequest={onDismiss()},
            title={Text(stringResource(R.string.archive_queue_skip))},
            text={Text(stringResource(R.string.archive_queue_skip_confirm))},
            confirmButton={TextButton(enabled=!busy,onClick={onConfirm()}){Text(stringResource(R.string.archive_queue_skip))}},
            dismissButton={TextButton(onClick={onDismiss()}){Text(stringResource(R.string.close))}})
}

@Composable
internal fun ArchiveClearQueueConfirmation(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    DpDialog(onDismissRequest = { onDismiss() },
        title = { Text(stringResource(R.string.archive_queue_clear)) },
        text = { Text(stringResource(R.string.archive_queue_clear_confirm)) },
        confirmButton = { TextButton(onClick = { onConfirm() }) { Text(stringResource(R.string.archive_queue_clear)) } },
        dismissButton = { TextButton(onClick = { onDismiss() }) { Text(stringResource(R.string.close)) } })
}

@Composable
internal fun ArchiveTranscriptionProgress(asrSegments: Int, onCancel: () -> Unit) {
        Text(stringResource(R.string.archive_asr_progress,asrSegments))
        TextButton(onClick = { onCancel() }) { Text(stringResource(R.string.archive_cancel_asr)) }
}
