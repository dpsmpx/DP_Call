// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale
import java.util.UUID
import kotlin.system.measureNanoTime

/** Run with :archive-core:benchmarkTranscriptPrefixes or :archive-core:benchmarkTranscriptFuzzy. No user data or timing assertions. */
object TranscriptPrefixBenchmark {
    @JvmStatic
    fun main(args: Array<String>) {
        val index = TranscriptIndex {}
        val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
        val fuzzy = args.singleOrNull() == "--fuzzy"
        val filter = if (fuzzy) TranscriptSearchFilter(fuzzyEdits = 2)
            else TranscriptSearchFilter(wordPrefixes = true)
        repeat(20_000) { call ->
            val segments = List(10) { i ->
                val text = if (i == 0) "Срок оплаты завтра" else "Обсудим сумму договора"
                val serial = 10 * call + i
                val suffix = if (fuzzy) buildString {
                    var n = serial
                    repeat(4) { append('а' + n % 32); n /= 32 }
                } else "номер$serial"
                TranscriptSegment(i * 500L, i * 500L + 400, "$text $suffix")
            }
            index.add(UUID(0, call.toLong()), LocalTranscript(model, segments)) { false }
        }
        val cases = if (fuzzy) listOf("оплота" to 50, "зевтро" to 50,
            "оплота зевтро" to 50, "абсудем договора" to 50,
            // Nine of the four-letter suffixes in contract rows are subsequences
            // of "завтра" (e.g. "зара") and legitimately match by two deletions.
            "договорр завтра" to 9, "пропуск" to 0)
        else listOf("сро опла" to 50, "дого обс" to 50, "ном" to 50,
            "номер19999" to 11, "опла номер12345" to 1, "неттакогослова" to 0)
        val timings = List(cases.size) { LongArray(40) }
        for (round in -10 until 40) {
            cases.forEachIndexed { i, (query, expected) ->
                val hits: List<TranscriptHit>
                val elapsed = measureNanoTime { hits = index.search(query, 50, filter) }
                check(hits.size == expected) { "Unexpected hit count for $query: ${hits.size} vs $expected" }
                if (round >= 0) timings[i][round] = elapsed
            }
        }
        index.close()
        cases.forEachIndexed { i, (query, count) ->
            val values = timings[i].sorted()
            System.out.printf(Locale.ROOT, "%s · %d hits · p50 %.2f ms · p95 %.2f ms%n",
                query, count, values[19] / 1e6, values[37] / 1e6)
        }
    }
}
