// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.archive.ScreeningDataset
import com.dpsmpx.dpcall.archive.ScreeningDatasetCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** User-initiated only, no phone number, request body, cookie or custom destination.
 * TLS platform validation, no redirect, exact byte cap and independent pinned digest. */
internal object ScreeningDatasetDownload {
    suspend fun fetch(entry: ScreeningDatasetCatalog.Entry): ScreeningDataset.Snapshot = withContext(Dispatchers.IO) {
        require(entry in ScreeningDatasetCatalog.approved)
        val connection = URL(entry.url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.useCaches = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("Cookie", "")
            connection.setRequestProperty("Accept", "text/plain, application/octet-stream")
            require(connection.responseCode == 200)
            require(connection.contentEncoding == null || connection.contentEncoding.equals("identity", true))
            val size = connection.contentLengthLong
            require(size == -1L || size == entry.bytes.toLong())
            val deadline = android.os.SystemClock.elapsedRealtime() + 20000L
            val bytes = connection.inputStream.use { stream ->
                val out = ByteArrayOutputStream(entry.bytes)
                val buffer = ByteArray(4096)
                while (true) {
                    ensureActive()
                    require(android.os.SystemClock.elapsedRealtime() <= deadline)
                    val count = stream.read(buffer)
                    if (count < 0) break
                    require(count > 0 && out.size() + count <= entry.bytes)
                    out.write(buffer,0,count)
                }
                out.toByteArray()
            }
            ensureActive()
            ScreeningDatasetCatalog.verify(entry,bytes)
        } finally { connection.disconnect() }
    }
}
