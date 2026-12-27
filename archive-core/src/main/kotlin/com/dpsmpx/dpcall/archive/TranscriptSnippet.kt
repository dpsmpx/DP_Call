// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.text.BreakIterator
import java.util.Locale

/** Presentation only. [spans] refer to the displayed text, [sourceRanges] to the original segment.
 * Both use UTF-16 offsets. Navigation always uses the unmodified TranscriptHit. */
class TranscriptSnippet private constructor(
    val text: String,
    val spans: List<IntRange>,
    val sourceRanges: List<IntRange>
) {
    companion object {
        const val MAX_LENGTH = 280
        // Reserve room for two separators and both outer ellipses.
        private const val CONTEXT = 264

        /** Project ordered, non-overlapping ranges from TranscriptHighlights without matching
         * across joins or changing the spelling, spacing or punctuation inside a fragment. */
        fun create(source: String, matches: List<IntRange>): TranscriptSnippet {
            if (source.length <= MAX_LENGTH) {
                return TranscriptSnippet(source, matches, listOf(source.indices))
            }
            val anchors = anchors(matches)
            val width = CONTEXT / anchors.size
            val boundaries = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(source) }
            val ranges = mutableListOf<IntRange>()
            for (anchor in anchors) {
                val window = window(source, anchor, width, boundaries)
                val previous = ranges.lastOrNull()
                if (previous != null && previous.last + 1 >= window.first) {
                    ranges[ranges.lastIndex] = previous.first..maxOf(previous.last, window.last)
                } else {
                    ranges.add(window)
                }
            }

            val result = StringBuilder()
            val spans = mutableListOf<IntRange>()
            if (ranges.first().first > 0) result.append("… ")
            for ((index, range) in ranges.withIndex()) {
                if (index > 0) result.append(" … ")
                val shift = result.length - range.first
                result.append(source, range.first, range.last + 1)
                for (match in matches) {
                    if (match.first > range.last) break
                    if (match.last < range.first) continue
                    spans.add((maxOf(match.first, range.first) + shift)..(minOf(match.last, range.last) + shift))
                }
            }
            if (ranges.last().last < source.lastIndex) result.append(" …")
            return TranscriptSnippet(result.toString(), spans, ranges)
        }

        // Keep nearby terms and phrases together. For distant matches choose up to three
        // representative locations, including the first and last marked words.
        private fun anchors(matches: List<IntRange>): List<IntRange> {
            if (matches.isEmpty()) return listOf(0..0)
            val first = matches.first()
            val last = matches.last()
            if (first == last || last.last - first.first < CONTEXT) return listOf(first.first..last.last)
            fun distance(span: IntRange) = minOf(span.first - first.last, last.first - span.last)
            val middle = matches.maxByOrNull(::distance)
            return if (middle != null && distance(middle) >= CONTEXT / 3) listOf(first, middle, last)
                else listOf(first, last)
        }

        private fun window(source: String, anchor: IntRange, width: Int, boundaries: BreakIterator): IntRange {
            val center = (anchor.first + anchor.last + 1) / 2
            var start = (center - width / 2).coerceIn(0, source.length - width)
            var end = start + width
            // Prefer a nearby space, without trimming into the selected match.
            if (start > 0) {
                for (i in start..minOf(anchor.first, start + 16)) {
                    if (source[i - 1].isWhitespace() && !source[i].isWhitespace()) {
                        start = i
                        break
                    }
                }
            }
            if (end < source.length) {
                for (i in end downTo maxOf(anchor.last + 1, end - 16)) {
                    if (source[i].isWhitespace() && !source[i - 1].isWhitespace()) {
                        end = i
                        break
                    }
                }
            }
            val left = if (boundaries.isBoundary(start)) start else boundaries.following(start)
            val right = if (boundaries.isBoundary(end)) end else boundaries.preceding(end)
            if (left < right && left <= anchor.last && right > anchor.first) return left until right
            // A single combining sequence may exceed the budget. Keep whole code points.
            if (source[start].isLowSurrogate()) start++
            if (source[end - 1].isHighSurrogate()) end--
            return start until end
        }
    }
}
