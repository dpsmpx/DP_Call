// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class BackupTransferTest {
    private val file = ByteArray(40_001) { it.toByte() }

    @Test fun verifiesAfterClosingDestinationAndSupportsShortReads() {
        var closed = false
        val out = object : ByteArrayOutputStream() {
            override fun close() { super.close(); closed = true }
        }
        BackupTransfer.writeAndVerify(file, { out }) {
            assertTrue(closed)
            val source = out.toByteArray().inputStream()
            object : InputStream() {
                override fun read(): Int = source.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = source.read(b, off, minOf(13, len))
            }
        }
        assertArrayEquals(file, out.toByteArray())
    }

    @Test fun rejectsShorterLongerDifferentOrUnreadableFiles() {
        for (returned in listOf(file.copyOf(40_000), file + 1.toByte(), file.reversedArray(), byteArrayOf())) {
            assertThrows(BackupReadbackException::class.java) {
                BackupTransfer.writeAndVerify(file, { ByteArrayOutputStream() }, { returned.inputStream() })
            }
        }
        assertThrows(BackupReadbackException::class.java) {
            BackupTransfer.writeAndVerify(file, { ByteArrayOutputStream() }, { throw IOException() })
        }
        assertThrows(CancellationException::class.java) {
            BackupTransfer.writeAndVerify(file, { ByteArrayOutputStream() }, { throw CancellationException() })
        }
    }

    @Test fun closedOrStalledProviderCannotReportSuccess() {
        val bad = object : ByteArrayOutputStream() {
            override fun close() { throw IOException("close failed") }
        }
        assertThrows(IOException::class.java) {
            BackupTransfer.writeAndVerify(file, { bad }, { error("must not read") })
        }
        val stalled = object : InputStream() {
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int) = 0
        }
        assertThrows(IOException::class.java) { BackupTransfer.read { stalled } }
    }

    @Test fun exactLimitAcceptedAndOversizedExportNeverOpensDestination() {
        val boundary = ByteArray(BackupCodec.MAX_FILE_BYTES)
        assertArrayEquals(boundary, BackupTransfer.read { boundary.inputStream() })
        val tooLarge = boundary + 0.toByte()
        assertThrows(BackupFormatException::class.java) { BackupTransfer.read { tooLarge.inputStream() } }
        assertThrows(BackupLimitException::class.java) {
            BackupTransfer.writeAndVerify(tooLarge, { error("must not truncate") }, { error("must not read") })
        }
    }
}
