// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

/** Main-thread, fixed-size window. Average in insertion order, as with the old deque. */
internal class RecentConcealment(private val capacity: Int = 3) {
    init { require(capacity > 0) }
    private val values = DoubleArray(capacity)
    private var next = 0
    private var size = 0

    fun add(value: Double) {
        values[next] = value
        next = (next + 1) % capacity
        if (size < capacity) size++
    }

    fun averageOrNull(): Double? {
        if (size == 0) return null
        var sum = 0.0
        var index = if (size == capacity) next else 0
        repeat(size) {
            sum += values[index]
            index = (index + 1) % capacity
        }
        return sum / size
    }

    fun clear() { next = 0; size = 0 }
}
