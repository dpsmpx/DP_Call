// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

/** Original retry schedule, separated from transport, generation and coroutine lifecycle. */
internal class RelayRetryBudget(private val delays: List<Long>, private val offlinePause: Long) {
    private var remaining = delays.sum()
    private var index = 0
    val hasTime: Boolean get() = remaining > 0

    fun nextPause(accepted: Boolean): Long =
        (if (accepted) delays.getOrElse(index++) { delays.last() } else offlinePause).coerceAtMost(remaining)

    // Called after the real cancellable delay, exactly as in the original loop.
    fun consume(pause: Long) { remaining -= pause }
}
