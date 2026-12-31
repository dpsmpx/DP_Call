// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import com.dpsmpx.dpcall.archive.LocalModelShelf
import com.dpsmpx.dpcall.archive.ModelTransport
import com.dpsmpx.dpcall.archive.RnnoiseArchive
import com.dpsmpx.dpcall.archive.ModelSpaceException
import com.dpsmpx.dpcall.archive.ModelIntegrityException
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.StringTokenizer
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

/** One pinned Xiph archive. No general tar extraction, executable code or Python checkpoints. */
internal class RnnoiseWeights(root: File) {
    private val dir = root.resolve("rnnoise-v1")
    private val model = dir.resolve("0b50c45.bin")
    private val archive = dir.resolve("download.part")
    private val staged = dir.resolve("weights.part")

    // Retain a verified archive if conversion was interrupted. Import uses a separate
    // file so that a bad document never destroys a resumable network download.
    private val shelf get() = LocalModelShelf(dir.toPath(), RESERVE + SIZE)

    fun pendingBytes(): Long = synchronized(lock) {
        if (!dir.exists()) return@synchronized 0L
        val current = shelf
        maxOf(current.partialBytes(RnnoiseArchive), current.inspect(RnnoiseArchive).storedBytes)
    }

    fun discardDownload() = synchronized(lock) { shelf.remove(RnnoiseArchive) }

    fun download(transport: ModelTransport, job: Job, progress: (Int) -> Unit) = synchronized(lock) {
        job.ensureActive()
        val file = shelf.download(RnnoiseArchive, transport, { !job.isActive }) { progress(it.toInt()) }
        progress(ARCHIVE_SIZE)
        prepare(file.toFile(), job)
    }

    fun present(): Boolean = synchronized(lock) {
        clearParts()
        model.isFile
    }

    private fun clearParts() {
        archive.delete()
        staged.delete()
    }

    fun delete() = synchronized(lock) {
        clearParts()
        discardDownload()
        check(!model.exists() || model.delete())
    }

    fun verified(): ByteArray = synchronized(lock) {
        require(model.length() == SIZE.toLong())
        val bytes = model.readBytes()
        require(bytes.size == SIZE && digest(bytes) == BLOB_HASH)
        bytes
    }

    fun install(input: InputStream, job: Job, progress: (Int) -> Unit) = synchronized(lock) {
        job.ensureActive()
        check(dir.isDirectory || dir.mkdirs())
        clearParts()
        try {
            val available = dir.usableSpace
            val required = ARCHIVE_SIZE + RESERVE + SIZE
            if (available < required) throw ModelSpaceException(required, available)
            val sha = MessageDigest.getInstance("SHA-256")
            var count = 0
            archive.outputStream().use { temp ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    job.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(n > 0 && n <= ARCHIVE_SIZE - count)
                    sha.update(buffer, 0, n)
                    temp.write(buffer, 0, n)
                    count += n
                    progress(count)
                }
            }
            require(count == ARCHIVE_SIZE && hex(sha.digest()) == RnnoiseArchive.sha256)
            prepare(archive, job)
        } finally {
            clearParts()
        }
    }

    private fun prepare(file: File, job: Job) {
        try {
            job.ensureActive()
            val available = dir.usableSpace
            if (available < RESERVE + SIZE) throw ModelSpaceException(RESERVE + SIZE, available)
            val weights = unpack(file, job)
            if (digest(weights) != BLOB_HASH) throw ModelIntegrityException()
            staged.writeBytes(weights)
            job.ensureActive()
            Files.move(staged.toPath(), model.toPath(), StandardCopyOption.ATOMIC_MOVE)
            discardDownload()
            Unit
        } finally {
            clearParts()
        }
    }

    companion object {
        const val URL = "https://media.xiph.org/rnnoise/models/rnnoise_data-0b50c45.tar.gz"
        val ARCHIVE_SIZE = RnnoiseArchive.bytes.toInt()
        const val SIZE = 5_530_816
        private const val RESERVE = 16L * 1024 * 1024
        // Little-endian output of upstream dump_weights_blob (50 arrays, including float weights).
        private const val BLOB_HASH = "35da861b090c25df53ba7f258b1ea55b1ea36d0c9063d9495bc145ada945c90e"
        private val lock = Any()
        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
        private fun digest(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

        // Fixed offset of src/rnnoise_data.c in the verified archive. Read only the
        // numeric initializer lines and emit the DNNw records from src/write_weights.c.
        private fun unpack(file: File, job: Job): ByteArray {
            val output = ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN)
            val declaration = Regex("""static const (float|int|opus_int8) (\w+)\[(\d+)] = \{""")
            file.inputStream().use { stream ->
                val gzip = GZIPInputStream(stream, 64 * 1024)
                gzip.bufferedReader(Charsets.US_ASCII).use { lines ->
                    var skip = 11_393_536L
                    while (skip > 0) {
                        job.ensureActive()
                        val skipped = gzip.skip(minOf(skip, 65536L))
                        check(skipped > 0)
                        skip -= skipped
                    }
                    repeat(50) {
                        var match: MatchResult? = null
                        while (match == null) match = declaration.matchEntire(checkNotNull(lines.readLine()))
                        val (type, name, count) = match.destructured
                        val size = count.toInt() * if (type == "opus_int8") 1 else 4
                        val padded = (size + 63) / 64 * 64
                        val data = output.position() + 64
                        output.putInt(0x774e4e44).putInt(0) // "DNNw" and format version
                        output.putInt(when (type) { "float" -> 0; "int" -> 1; else -> 3 })
                        output.putInt(size).putInt(padded).put(name.toByteArray(Charsets.US_ASCII))
                        output.position(data)
                        while (output.position() < data + size) {
                            job.ensureActive()
                            val tokens = StringTokenizer(checkNotNull(lines.readLine()), " ,\t")
                            while (tokens.hasMoreTokens()) {
                                val token = tokens.nextToken()
                                when (type) {
                                    // Match the upstream unsuffixed C literals (double, then float).
                                    "float" -> output.putFloat(token.toDouble().toFloat())
                                    "int" -> output.putInt(token.toInt())
                                    else -> output.put(token.toByte())
                                }
                            }
                        }
                        check(output.position() == data + size)
                        output.position(data + padded)
                    }
                }
            }
            check(!output.hasRemaining())
            return output.array()
        }
    }
}
