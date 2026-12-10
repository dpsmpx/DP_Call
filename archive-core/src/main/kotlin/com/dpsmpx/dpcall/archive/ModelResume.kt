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
                throw IOException("Unexpected full response")
            return 0
        }
        if (response.status != 206 || requested == 0L) throw IOException("Unexpected partial response")
        val match = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matchEntire(response.contentRange.orEmpty())
            ?: throw IOException("Invalid Content-Range")
        val (first,last,size) = match.destructured
        if (first.toLongOrNull() != requested || last.toLongOrNull() != total-1 || size.toLongOrNull() != total ||
            response.contentLength != total-requested) throw IOException("Unexpected partial range")
        return requested
    }
}
