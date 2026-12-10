// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Streaming mono PCM16 linear interpolation. Chunk boundaries do not reset phase.
 * Baseline speech resampler; high-quality anti-aliasing is a separate benchmark task. */
class PcmResampler(private val sourceRate: Int, private val targetRate: Int = 16_000) {
    init { require(sourceRate in 4_000..192_000 && targetRate in 4_000..192_000) }
    private var frame = 0L
    private var next = 0L // target output position in sourceRate units
    private var previous = 0
    fun accept(sample: Int, emit: (Short) -> Unit) {
        require(sample in Short.MIN_VALUE..Short.MAX_VALUE)
        val current = frame * targetRate.toLong()
        if (frame == 0L) {
            emit(sample.toShort())
            next += sourceRate
        } else {
            val left = current - targetRate
            while (next <= current) {
                val weight = next-left
                val interpolated = (previous.toLong() * (targetRate-weight) + sample.toLong()*weight) / targetRate
                emit(interpolated.toShort())
                next += sourceRate
            }
        }
        previous = sample
        frame++
    }
}
