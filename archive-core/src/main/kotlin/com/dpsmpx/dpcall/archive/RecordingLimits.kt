// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** User-visible duration choices; journal byte and free-space bounds remain independent. */
object RecordingLimits {
    const val DEFAULT_MINUTES=15
    val choices:List<Int> = listOf(5,15,30,60)
    fun normalize(minutes:Int):Int=minutes.takeIf{it in choices}?:DEFAULT_MINUTES
    fun durationMs(minutes:Int):Long {
        require(minutes in choices)
        return minutes*60_000L
    }
}
