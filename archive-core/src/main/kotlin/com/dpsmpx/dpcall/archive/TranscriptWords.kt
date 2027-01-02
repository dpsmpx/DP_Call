// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Character offsets refer only to the original recognition. All intervals are half-open.
 * The score is a decoder hint in thousandths, never an estimate of word error rate. */
data class TranscriptWord(
    val from: Int, val until: Int, val startMs: Long, val endMs: Long, val score: Int?
) {
    init {
        require(from >= 0 && from < until && until <= TranscriptCorrections.MAX_TEXT_BYTES)
        require(startMs >= 0 && endMs > startMs && endMs <= Int.MAX_VALUE)
        require(score == null || score in 0..1000)
    }
    val needsReview get() = score != null && score < REVIEW_THRESHOLD

    companion object {
        const val REVIEW_THRESHOLD = 700
        const val MAX_PER_SEGMENT = 4096
        const val MAX_TOTAL = 200_000

        /** Only retain a complete, unambiguous mapping of words to the source string. */
        fun matches(segment: TranscriptSegment, original: String, words: List<TranscriptWord>): Boolean {
            if (words.size !in 1..MAX_PER_SEGMENT || words.first().startMs != segment.startMs ||
                words.last().endMs != segment.endMs) return false
            var end = 0
            var time = segment.startMs
            for (word in words) {
                if (word.startMs < time || word.until > original.length ||
                    (end > 0 && word.from <= end)) return false
                while (end < word.from) if (!original[end++].isWhitespace()) return false
                while (end < word.until) if (original[end++].isWhitespace()) return false
                time = word.endMs
            }
            while (end < original.length) if (!original[end++].isWhitespace()) return false
            return true
        }
    }
}

/** Return no highlight during silence or outside the segment. */
fun List<TranscriptWord>.wordAt(ms: Long): TranscriptWord? {
    var low = 0
    var high = size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (this[mid].endMs <= ms) low = mid + 1 else high = mid
    }
    return getOrNull(low)?.takeIf { it.startMs <= ms }
}
