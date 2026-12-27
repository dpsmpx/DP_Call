// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale

/** Shared token matcher. Advancing after a complete match also finds overlapping phrases. */
internal class TranscriptPhrase(private val tokens: List<String>) {
    private val prefix = IntArray(tokens.size)

    init {
        for (i in 1 until tokens.size) prefix[i] = advance(prefix[i - 1], tokens[i])
    }

    fun advance(matched: Int, token: String): Int {
        var k = matched
        while (k > 0 && (k == tokens.size || token != tokens[k])) k = prefix[k - 1]
        return if (token == tokens[k]) k + 1 else k
    }
}

/** Presentation only. Takes an already selected segment and returns UTF-16 ranges
 * in its original text. Neither the query nor the ranges belong to the index. */
class TranscriptHighlights(input: ArchiveSearchInput) {
    private val query = TranscriptIndex.tokens(input.query)
    private val terms = query.toSet()
    private val phrase = if (input.phraseOnly) TranscriptPhrase(query) else null
    private val prefixes = if (input.wordPrefixes) terms.sortedByDescending { it.length } else null
    private val fuzzy = if (input.fuzzyEdits > 0) TranscriptFuzzy(terms.toList(), input.fuzzyEdits) else null

    fun ranges(text: String, checkpoint: () -> Unit = {}): List<IntRange> {
        checkpoint()
        if (terms.size !in 1..TranscriptIndex.MAX_TERMS) return emptyList()
        val normalized = TranscriptIndex.normalize(text)
        val offsets = if (normalized.length == text.length) null
            else sourceOffsets(text, normalized.length, checkpoint) ?: return emptyList()
        fun original(range: IntRange): IntRange = if (offsets == null) range
            else offsets[range.first]..offsets[range.last]

        val result = ArrayList<IntRange>()
        val window = if (phrase != null) arrayOfNulls<IntRange>(query.size) else null
        var matched = 0
        var count = 0
        var firstUnmarked = 0
        for (match in TranscriptIndex.words(normalized)) {
            if (count % 64 == 0) checkpoint()
            val word = match.value
            if (phrase != null && window != null) {
                window[count % window.size] = match.range
                matched = phrase.advance(matched, word)
                if (matched == query.size) {
                    // Walk only newly matched words. A phrase may overlap the previous one.
                    val start = maxOf(firstUnmarked, count + 1 - window.size)
                    for (i in start..count) {
                        result.add(original(checkNotNull(window[i % window.size])))
                        if (result.size == MAX_SPANS) break
                    }
                    firstUnmarked = count + 1
                }
            } else {
                val length = when {
                    word in terms -> word.length
                    prefixes != null -> prefixes.firstOrNull { word.startsWith(it) }?.length ?: 0
                    fuzzy?.matches(word) == true -> word.length
                    else -> 0
                }
                if (length > 0) result.add(original(match.range.first until match.range.first + length))
            }
            if (result.size == MAX_SPANS) break
            count++
        }
        checkpoint()
        return result
    }

    // Lowercasing can expand a code point (e.g. İ → i + combining dot).
    // Only build a map for such segments. Never split a supplementary letter.
    private fun sourceOffsets(text: String, size: Int, checkpoint: () -> Unit): IntArray? {
        val offsets = IntArray(size)
        var source = 0
        var target = 0
        var steps = 0
        while (source < text.length) {
            if (steps++ % 128 == 0) checkpoint()
            val width = Character.charCount(text.codePointAt(source))
            val folded = text.substring(source, source + width).lowercase(Locale.ROOT)
            if (target + folded.length > size) return null
            for (j in folded.indices) offsets[target++] = source + minOf(j, width - 1)
            source += width
        }
        return offsets.takeIf { target == size }
    }

    companion object {
        // Bound Compose layout work even for a 64 KiB segment full of single-letter words.
        const val MAX_SPANS = 256
    }
}
