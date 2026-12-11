// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import java.util.concurrent.CancellationException

data class BatchProgress(
    val total: Int,
    val added: Int = 0,
    val duplicates: Int = 0,
    val rejected: Int = 0,
    val failed: Int = 0
) {
    val processed: Int get() = added + duplicates + rejected + failed
}

/** Synchronous worker contract. Platform runs it off the main thread.
 * Source-specific I/O failures are counted, but authorization/cancellation and
 * integrity errors propagate; a failed catalog must not be silently ignored. */
object BatchImport {
    fun run(
        sources: List<AudioSource>,
        importer: (AudioSource) -> ImportResult,
        cancelled: () -> Boolean = { false },
        progress: (BatchProgress) -> Unit = {}
    ): BatchProgress {
        var result = BatchProgress(sources.size)
        progress(result)
        for (source in sources) {
            if (cancelled()) throw CancellationException("Import cancelled")
            // Cancellation also works during a large source read.
            val guarded = source.copy(open = {
                object : java.io.FilterInputStream(source.open()) {
                    private fun guard() { if (cancelled()) throw CancellationException("Import cancelled") }
                    override fun read(): Int { guard(); return super.read() }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        guard()
                        return super.read(b, off, len)
                    }
                }
            })
            // Stop the batch on storage/permission/integrity errors rather than
            // retrying every remaining file on a full disk or locked archive.
            result = when (importer(guarded)) {
                is ImportResult.Added -> result.copy(added = result.added + 1)
                is ImportResult.Duplicate -> result.copy(duplicates = result.duplicates + 1)
                is ImportResult.Rejected -> result.copy(rejected = result.rejected + 1)
            }
            progress(result)
        }
        return result
    }
}
