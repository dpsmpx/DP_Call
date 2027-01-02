// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.data

import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

internal class BackupReadbackException(cause: Throwable? = null) : IOException("Backup readback failed", cause)

/** A document provider may accept a write and then return a short, old, or appended file. */
internal object BackupTransfer {
    fun read(open: () -> InputStream): ByteArray = open().use { stream ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            if (count == 0) throw IOException("Backup stream made no progress")
            if (count > BackupCodec.MAX_FILE_BYTES - out.size()) throw BackupFormatException("File is too large")
            out.write(buffer, 0, count)
        }
        out.toByteArray()
    }

    fun writeAndVerify(file: ByteArray, openOutput: () -> OutputStream, openInput: () -> InputStream) {
        if (file.size !in 1..BackupCodec.MAX_FILE_BYTES) throw BackupLimitException()
        openOutput().use { it.write(file) }
        val returned = try {
            read(openInput)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw BackupReadbackException(e)
        }
        if (!returned.contentEquals(file)) throw BackupReadbackException()
    }
}
