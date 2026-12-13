// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ArchiveRecording

/** Player UI only: authenticated media source, audio focus and cleanup stay in activity. */
@Composable
internal fun ArchivePlaybackPanel(record:ArchiveRecording,ready:Boolean,playing:Boolean,
    positionMs:Int,durationMs:Int,speed:Float,onToggle:()->Unit,onSeek:(Int)->Unit,
    onSpeed:()->Unit,onClose:()->Unit){
    Text(record.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
    else {
        var dragging by remember(record.id) { mutableStateOf<Float?>(null) }
        Slider(value = dragging ?: positionMs.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { onSeek(it.toInt()) }; dragging = null },
            valueRange = 0f..durationMs.coerceAtLeast(1).toFloat())
        Text(stringResource(R.string.archive_position, archiveFormatTime(positionMs),archiveFormatTime(durationMs)))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = onToggle) { Text(stringResource(if (playing) R.string.archive_pause else R.string.archive_play)) }
            TextButton(onClick = { onSeek(positionMs-15_000) }) { Text("−15s") }
            TextButton(onClick = { onSeek(positionMs+15_000) }) { Text("+15s") }
            TextButton(onClick = onSpeed, enabled = playing) { Text("${speed}×") }
        }
    }
    TextButton(onClick = onClose) { Text(stringResource(R.string.archive_stop_playback)) }
}
