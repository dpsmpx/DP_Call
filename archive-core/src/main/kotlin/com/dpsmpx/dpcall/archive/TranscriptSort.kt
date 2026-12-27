// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.PriorityQueue
import java.util.UUID

enum class TranscriptSort(val wireId: Int) {
    RELEVANCE(0), NEWEST(1), OLDEST(2)
}

/** The file timestamp can differ from the call time. Use the same fallback as the archive list. */
val ArchiveRecording.transcriptSortTimeMs: Long get() = sourceModifiedAtMs ?: importedAtMs

/** Keep only the best [limit] row indices, even when the query matches the entire archive.
 * Equal dates group recordings deterministically. Within a recording always read forwards. */
internal class TranscriptDateResults(
    private val limit: Int,
    sort: TranscriptSort,
    private val rows: List<TranscriptHit>,
    dates: Map<UUID, Long>
) {
    private val order = Comparator<Int> { a, b ->
        val left = rows[a]
        val right = rows[b]
        val time = dates.getValue(left.recordingId).compareTo(dates.getValue(right.recordingId))
        when {
            time != 0 -> if (sort == TranscriptSort.NEWEST) -time else time
            left.recordingId != right.recordingId -> left.recordingId.compareTo(right.recordingId)
            left.startMs != right.startMs -> left.startMs.compareTo(right.startMs)
            else -> a.compareTo(b)
        }
    }
    private val heap = PriorityQueue(limit, order.reversed())

    fun offer(index: Int) {
        if (heap.size == limit) {
            if (order.compare(index, heap.peek()) >= 0) return
            heap.remove()
        }
        heap.add(index)
    }

    fun results() = heap.sortedWith(order).map { rows[it] }
}
