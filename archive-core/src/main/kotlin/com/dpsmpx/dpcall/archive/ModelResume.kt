// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.Closeable
import java.io.IOException
import java.io.InputStream

data class ModelResponse(val status: Int, val contentRange: String?, val contentLength: Long,
                         val input: InputStream) : Closeable {
    override fun close() = input.close()
}
fun interface ModelTransport { fun open(offset: Long): ModelResponse }

object ModelRange {
    /** Strict open-ended byte range; a complete 200 response restarts from zero. */
    fun start(response: ModelResponse, requested: Long, total: Long): Long {
        require(requested in 0 until total)
        if (response.status == 200) {
            if (response.contentRange != null || (response.contentLength != -1L && response.contentLength != total))
                throw ModelResponseException()
            return 0
        }
        if (response.status != 206 || requested == 0L) throw ModelResponseException()
        val match = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matchEntire(response.contentRange.orEmpty())
            ?: throw ModelResponseException()
        val (first,last,size) = match.destructured
        if (first.toLongOrNull() != requested || last.toLongOrNull() != total-1 || size.toLongOrNull() != total ||
            (response.contentLength != -1L && response.contentLength != total-requested)) throw ModelResponseException()
        return requested
    }
}

/** Public diagnostics only. Never include a signed redirect URL, file path or server body. */
class ModelSpaceException(val required: Long, val available: Long) : IOException("Insufficient model storage")
class ModelIntegrityException : IOException("Model integrity mismatch")
class ModelResponseException(val status: Int? = null) : IOException("Invalid model response")
class ModelInterruptedException : IOException("Incomplete model download")
class ExistingModelException : IOException("Remove the damaged installed model first")

object RnnoiseArchive : ModelWeight {
    override val sha256 = "4ac81c5c0884ec4bd5907026aaae16209b7b76cd9d7f71af582094a2f98f4b43"
    override val bytes = 22_270_507L
}
