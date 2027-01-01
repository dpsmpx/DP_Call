// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui

import android.hardware.display.DisplayManager
import android.view.Display
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.dpsmpx.dpcall.audio.WaveformBudget
import com.dpsmpx.dpcall.audio.WaveformStop
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.sqrt

private const val BARS = 48

// A proximity blank can turn the display off without pausing the call activity.
private fun displayOn(view: View) = callbackFlow<Boolean> {
    val manager = view.context.getSystemService(DisplayManager::class.java)
    fun update() { trySend(view.display?.state == Display.STATE_ON) }
    val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(id: Int) = update()
        override fun onDisplayAdded(id: Int) = update()
        override fun onDisplayRemoved(id: Int) = update()
    }
    manager.registerDisplayListener(listener, null)
    update()
    awaitClose { manager.unregisterDisplayListener(listener) }
}.distinctUntilChanged()

/** The entire producer belongs to a visible, focused screen. Both sources publish on Main. */
@Composable
internal fun LiveWaveform(source: Any, stopped: (WaveformStop) -> Unit,
                          stream: suspend ((Int) -> Unit) -> WaveformStop) = key(source) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val drawBudget = remember { WaveformBudget() }
    val bars = remember { IntArray(BARS) }
    var next by remember { mutableIntStateOf(-1) }
    var visible by remember { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.primary
    if (visible && LocalWindowInfo.current.isWindowFocused) {
        LaunchedEffect(lifecycle, view) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                displayOn(view).collectLatest { on ->
                    if (!on) return@collectLatest
                    try {
                        val result = stream { peak ->
                            if (drawBudget.exceeded) stopped(WaveformStop.SLOW)
                            else {
                                val index = next.coerceAtLeast(0)
                                bars[index] = peak
                                next = (index + 1) % BARS
                            }
                        }
                        stopped(result)
                    } finally {
                        bars.fill(0)
                        next = -1
                    }
                }
            }
        }
    }
    // Read state in the draw phase only. Slider and archive list do not recompose per peak.
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }) {
        val start = next
        if (start < 0) return@Canvas
        val started = System.nanoTime()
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
