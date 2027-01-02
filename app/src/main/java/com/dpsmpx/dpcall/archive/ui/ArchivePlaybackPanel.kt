// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.Icons
import android.media.MediaPlayer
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
    positionMs:Int,durationMs:Int,speed:Float,seeking:Boolean,repeatActive:Boolean,onToggle:()->Unit,onSeek:(Int)->Unit,
    onSpeed:()->Unit,onCancelRepeat:()->Unit,onClose:()->Unit,
    player: MediaPlayer?, navigationOpen: Boolean,
    skipSilence:Boolean,canSkipSilence:Boolean,onSkipSilence:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(record.displayName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.archive_stop_playback)) }
    }
    if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
    else {
        var dragging by remember(record.id) { mutableStateOf<Float?>(null) }
        Slider(value = (dragging ?: positionMs.toFloat()).coerceIn(0f,durationMs.coerceAtLeast(1).toFloat()),enabled=!seeking,
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { onSeek(it.toInt()) }; dragging = null },
            valueRange = 0f..durationMs.coerceAtLeast(1).toFloat())
        PlaybackWaveformControl(player, playing && !seeking && dragging == null && !navigationOpen,
            stringResource(R.string.archive_position, archiveFormatTime(positionMs), archiveFormatTime(durationMs)))
        ActionFlow {
            FilledIconButton(enabled = !seeking, onClick = onToggle) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    stringResource(if (playing) R.string.archive_pause else R.string.archive_play))
            }
            TextButton(enabled = !seeking, onClick = { onSeek((positionMs.toLong() - 15_000L).coerceAtLeast(0).toInt()) }) {
                Text(stringResource(R.string.ui_rewind))
            }
            TextButton(enabled = !seeking, onClick = { onSeek((positionMs.toLong() + 15_000L).coerceAtMost(durationMs.toLong()).toInt()) }) {
                Text(stringResource(R.string.ui_forward))
            }
            TextButton(onClick = onSpeed, enabled = playing && !seeking) { Text("$speed×") }
        }
    }
    if(ready&&canSkipSilence)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
        Checkbox(checked=skipSilence,enabled=!seeking||skipSilence,onCheckedChange=onSkipSilence)
        Text(stringResource(R.string.home_skip_digital_silence),style=MaterialTheme.typography.bodySmall)
    }
    if(repeatActive)TextButton(onClick=onCancelRepeat){Text(stringResource(R.string.home_playback_repeat_stop))}
}
