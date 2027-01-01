// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.audio

internal const val WAVE_INTERVAL_MS = 80L
internal enum class WaveformStop { UNAVAILABLE, SLOW }

/** Separate counters for effect reads and Canvas work, each confined to its caller. */
internal class WaveformBudget(private val limitNanos: Long = 8_000_000L) {
    private var slow = 0
    val exceeded get() = slow >= 3
    fun record(nanos: Long) {
        if (!exceeded) slow = if (nanos > limitNanos) slow + 1 else 0
    }
}
