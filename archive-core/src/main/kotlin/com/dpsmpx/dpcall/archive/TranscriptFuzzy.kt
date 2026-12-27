// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Bounded Levenshtein matching on normalized words. Every dictionary entry
 * contributes its posting list at most once, even when it matches several terms. */
internal class TranscriptFuzzy(private val terms: List<String>, edits: Int) {
    private val budgets = IntArray(terms.size) { i ->
        val term = terms[i]
        when {
            term.length !in 4..48 || !term.all(Char::isLetter) -> 0
            term.length < 6 -> 1
            else -> edits
        }
    }

    private fun candidate(word: String) = word.length in 3..50 && word.all(Char::isLetter)

    private fun cost(i: Int, word: String, letters: Boolean): Int = when {
        terms[i] == word -> 0
        !letters || budgets[i] == 0 -> 3
        else -> distance(terms[i], word, budgets[i])
    }

    fun matches(word: String): Boolean {
        val letters = candidate(word)
        return terms.indices.any { cost(it, word, letters) <= 2 }
    }

    fun append(
        whole: List<TranscriptHit>, limit: Int, filter: TranscriptSearchFilter,
        rows: List<TranscriptHit>, postings: Map<String, TranscriptPosting>, checkpoint: () -> Unit
    ): List<TranscriptHit> {
        checkpoint()
        if (budgets.none { it > 0 }) return whole
        // Numbers, identifiers and short terms still have to appear verbatim.
        for (i in terms.indices) if (budgets[i] == 0 && terms[i] !in postings) return whole
        val one = IntArray(rows.size)
        val two = if (2 in budgets) IntArray(rows.size) else null
        val all = -1 ushr (Int.SIZE_BITS - terms.size)
        var steps = 0
        for ((word, posting) in postings) {
            if (steps++ % 128 == 0) checkpoint()
            val letters = candidate(word)
            var close = 0
            var farther = 0
            for (i in terms.indices) {
                val bit = 1 shl i
                when (cost(i, word, letters)) {
                    0, 1 -> close = close or bit
                    2 -> farther = farther or bit
                }
            }
            if (close == 0 && farther == 0) continue
            for (j in 0 until posting.size) {
                if (steps++ % 128 == 0) checkpoint()
                val row = posting[j]
                one[row] = one[row] or close
                if (two != null) two[row] = two[row] or farther
            }
        }

        // Stable tiers by the largest edit count required by any term.
        val seen = whole.toHashSet()
        val result = ArrayList<TranscriptHit>(limit)
        result.addAll(whole)
        fun collect(extra: IntArray?) {
            for (i in rows.indices) {
                if (i % 128 == 0) checkpoint()
                if (extra == null) {
                    if (one[i] != all) continue
                } else if (one[i] == all || (one[i] or extra[i]) != all) continue
                val row = rows[i]
                if (filter.accepts(row) && row !in seen) result.add(row)
                if (result.size == limit) return
            }
        }
        collect(null)
        if (two != null && result.size < limit) collect(two)
        checkpoint()
        return result
    }

    companion object {
        /** Returns 3 for distances outside the budget. At the first mismatch
         * every minimum edit path starts by skipping one or both characters.
         * With at most two edits we can test the three suffixes in linear time. */
        internal fun distance(a: String, b: String, budget: Int): Int {
            if (kotlin.math.abs(a.length - b.length) > budget) return 3
            var i = 0
            while (i < a.length && i < b.length && a[i] == b[i]) i++
            if (i == a.length || i == b.length) return kotlin.math.abs(a.length - b.length)
            if (equalTail(a, i + 1, b, i + 1) || equalTail(a, i + 1, b, i) ||
                equalTail(a, i, b, i + 1)) return 1
            if (budget == 2 && (withinOne(a, i + 1, b, i + 1) ||
                    withinOne(a, i + 1, b, i) || withinOne(a, i, b, i + 1))) return 2
            return 3
        }

        private fun equalTail(a: String, i: Int, b: String, j: Int): Boolean =
            a.length - i == b.length - j && a.regionMatches(i, b, j, a.length - i)

        private fun withinOne(a: String, start: Int, b: String, other: Int): Boolean {
            val delta = (a.length - start) - (b.length - other)
            if (delta !in -1..1) return false
            var i = start
            var j = other
            while (i < a.length && j < b.length) {
                if (a[i] != b[j]) return equalTail(a, if (delta < 0) i else i + 1,
                    b, if (delta > 0) j else j + 1)
                i++
                j++
            }
            return true
        }
    }
}
