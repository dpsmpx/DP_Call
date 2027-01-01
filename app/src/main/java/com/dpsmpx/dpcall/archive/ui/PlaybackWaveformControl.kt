// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.platform.WaveformBudget
import com.dpsmpx.dpcall.archive.platform.WaveformStop
import com.dpsmpx.dpcall.archive.platform.streamWaveform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

// Serialize teardown and reattachment during rapid pause, seek and toggle sequences.
private val effectLease = Mutex()

@Composable
internal fun PlaybackWaveformControl(player: MediaPlayer?, active: Boolean, position: String) = key(player) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        enabled = granted
        message = if (granted) 0 else R.string.home_wave_permission
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(position, Modifier.weight(1f))
        Row(Modifier.heightIn(min = 48.dp).toggleable(enabled, role = Role.Switch) { checked ->
            message = 0
            if (checked && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
                message = R.string.home_wave_permission
            } else enabled = checked
        }, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_wave_live), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(8.dp))
            Switch(checked = enabled, onCheckedChange = null)
        }
    }
    if (message != 0) Text(stringResource(message), style = MaterialTheme.typography.bodySmall)
    if (message == R.string.home_wave_permission) {
        TextButton(onClick = { permission.launch(Manifest.permission.RECORD_AUDIO) }) {
            Text(stringResource(R.string.home_wave_request))
        }
    }
    if (enabled && player != null) {
        var visible by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth().height(40.dp).onGloballyPositioned {
            visible = !it.boundsInWindow().isEmpty
        }) {
            if (!active) {
                Text(stringResource(R.string.home_wave_wait), Modifier.align(Alignment.Center),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (visible && LocalWindowInfo.current.isWindowFocused) {
                WaveformCanvas(player) { reason ->
                    enabled = false
                    message = if (reason == WaveformStop.SLOW) R.string.home_wave_slow else R.string.home_wave_unavailable
                }
            }
        }
    }
}

private const val BARS = 48

@Composable
private fun WaveformCanvas(player: MediaPlayer, stopped: (WaveformStop) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val drawBudget = remember { WaveformBudget() }
    val bars = remember { IntArray(BARS) }
    var next by remember { mutableIntStateOf(0) }
    val color = MaterialTheme.colorScheme.primary
    LaunchedEffect(lifecycle, player) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                val session = runCatching { player.audioSessionId }.getOrDefault(0)
                val result = withContext(Dispatchers.IO) {
                    effectLease.withLock {
                        streamWaveform(session) { peak ->
                            withContext(Dispatchers.Main.immediate) display@{
                                if (drawBudget.exceeded) {
                                    stopped(WaveformStop.SLOW)
                                    return@display
                                }
                                bars[next] = peak
                                next = (next + 1) % BARS
                            }
                        }
                    }
                }
                stopped(result)
            } finally {
                bars.fill(0)
                next = 0
            }
        }
    }
    // Read state in the draw phase only. Slider and archive list do not recompose per peak.
    Canvas(Modifier.fillMaxSize()) {
        val started = System.nanoTime()
        val start = next
        val step = size.width / BARS
        val stroke = minOf(step * .55f, 4.dp.toPx())
        val center = size.height / 2
        for (i in 0 until BARS) {
            val x = (i + .5f) * step
            val h = sqrt(bars[(start + i) % BARS] / 128f) * (center - stroke / 2)
            drawLine(color, Offset(x, center - h), Offset(x, center + h),
                strokeWidth = stroke, cap = StrokeCap.Round, alpha = .25f + .75f * i / (BARS - 1))
        }
        drawBudget.record(System.nanoTime() - started)
    }
}
