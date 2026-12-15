// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Ascending row IDs. Most sparse terms need only the inline first ID.
 * Remaining IDs use a primitive array allocated on the second distinct row. */
internal class TranscriptPosting {
    private var first = 0
    private var tail: IntArray? = null
    var size = 0
        private set

    fun add(value: Int): Boolean {
        if (size == 0) {
            first = value
            size = 1
            return true
        }
        if (get(size - 1) == value) return false
        var rest = tail
        if (rest == null) {
            rest = IntArray(3)
            tail = rest
        } else if (size - 1 == rest.size) {
            rest = rest.copyOf(size * 2 - 1)
            tail = rest
        }
        rest[size - 1] = value
        size++
        return true
    }

    fun contains(value: Int): Boolean {
        if (size == 0) return false
        if (value == first) return true
        return tail?.binarySearch(value, 0, size - 1)?.let { it >= 0 } ?: false
    }

    operator fun get(index: Int): Int {
        require(index in 0 until size)
        return if (index == 0) first else tail!![index - 1]
    }
}
