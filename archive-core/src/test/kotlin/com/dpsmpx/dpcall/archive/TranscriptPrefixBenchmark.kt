// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale
import java.util.UUID
import kotlin.system.measureNanoTime

/** Run with :archive-core:benchmarkTranscriptPrefixes. No user data or timing assertions. */
object TranscriptPrefixBenchmark {
    @JvmStatic
    fun main(args: Array<String>) {
        val index = TranscriptIndex {}
        val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
        val filter = TranscriptSearchFilter(wordPrefixes = true)
        repeat(20_000) { call ->
            val segments = List(10) { i ->
                val text = if (i == 0) "Срок оплаты завтра" else "Обсудим сумму договора"
                TranscriptSegment(i * 500L, i * 500L + 400, "$text номер${10 * call + i}")
            }
            index.add(UUID(0, call.toLong()), LocalTranscript(model, segments)) { false }
        }
        val cases = listOf("сро опла" to 50, "дого обс" to 50, "ном" to 50,
            "номер19999" to 11, "опла номер12345" to 1, "неттакогослова" to 0)
        val timings = List(cases.size) { LongArray(40) }
        for (round in -10 until 40) {
            cases.forEachIndexed { i, (query, expected) ->
                val hits: List<TranscriptHit>
                val elapsed = measureNanoTime { hits = index.search(query, 50, filter) }
                check(hits.size == expected) { "Unexpected hit count for $query" }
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
