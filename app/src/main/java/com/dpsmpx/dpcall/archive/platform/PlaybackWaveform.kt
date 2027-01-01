// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.media.audiofx.Visualizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import kotlin.math.abs

internal interface WaveformSource : Closeable {
    fun read(samples: ByteArray): Boolean
}

/** Session zero is the entire system mix. Never fall back to it. */
private fun playerSource(session: Int): WaveformSource {
    require(session > 0)
    val effect = Visualizer(session)
    try {
        check(!effect.enabled)
        check(effect.setCaptureSize(SAMPLE_COUNT) == Visualizer.SUCCESS)
        check(effect.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED) == Visualizer.SUCCESS)
        check(effect.setEnabled(true) == Visualizer.SUCCESS)
        return object : WaveformSource {
            override fun read(samples: ByteArray) = effect.getWaveForm(samples) == Visualizer.SUCCESS
            override fun close() {
                try { effect.setEnabled(false) } finally { effect.release() }
            }
        }
    } catch (failure: Throwable) {
        effect.release()
        throw failure
    }
}

private const val SAMPLE_COUNT = 256
internal const val WAVE_INTERVAL_MS = 80L
internal enum class WaveformStop { UNAVAILABLE, SLOW }

/** Separate counters for effect reads and Canvas work, each confined to its caller. */
internal class WaveformBudget {
    private var slow = 0
    val exceeded get() = slow >= 3
    fun record(nanos: Long) {
        if (!exceeded) slow = if (nanos > 8_000_000L) slow + 1 else 0
    }
}

internal fun unsignedPeak(samples: ByteArray): Int {
    var peak = 0
    for (sample in samples) peak = maxOf(peak, abs((sample.toInt() and 255) - 128))
    return peak
}

/** Called on IO. One reusable snapshot, no queue. Back pressure drops time instead of
 * building a backlog. Acquire and release in the same scope even on cancellation. */
internal suspend fun streamWaveform(
    session: Int,
    open: (Int) -> WaveformSource = ::playerSource,
    now: () -> Long = System::nanoTime,
    publish: suspend (Int) -> Unit
): WaveformStop {
    if (session <= 0) return WaveformStop.UNAVAILABLE
    val samples = ByteArray(SAMPLE_COUNT)
    try {
        currentCoroutineContext().ensureActive()
        open(session).use { source ->
            val budget = WaveformBudget()
            while (true) {
                currentCoroutineContext().ensureActive()
                val start = now()
                if (!source.read(samples)) return WaveformStop.UNAVAILABLE
                val peak = unsignedPeak(samples)
                budget.record(now() - start)
                if (budget.exceeded) return WaveformStop.SLOW
                currentCoroutineContext().ensureActive()
                publish(peak)
                delay(WAVE_INTERVAL_MS)
            }
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        return WaveformStop.UNAVAILABLE
    } catch (_: LinkageError) {
        // Vendor build missing the optional audio effect JNI.
        return WaveformStop.UNAVAILABLE
    } finally {
        samples.fill(0)
    }
}
