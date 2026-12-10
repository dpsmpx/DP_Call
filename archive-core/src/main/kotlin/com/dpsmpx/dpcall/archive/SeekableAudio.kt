// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.Closeable
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Path
import javax.crypto.Cipher
import javax.crypto.SecretKey

/** Random access to authenticated audio, without a plaintext file. Reads may be short. */
interface SeekableAudio : Closeable {
    val size: Long
    fun readAt(position: Long, destination: ByteArray, offset: Int, length: Int): Int
}

internal class ChunkAudioReader(
    path: Path,
    private val key: SecretKey,
    private val context: ByteArray,
    override val size: Long,
    private val guard: () -> Unit
) : SeekableAudio {
    private data class Chunk(val position: Long, val offset: Long, val length: Int)
    private val file = RandomAccessFile(path.toFile(), "r")
    private val chunks = ArrayList<Chunk>()
    private var cached = -1
    private var clear = ByteArray(0)
    private var closed = false

    init {
        try {
            guard()
            if (size <= 0 || file.readInt() != AuthenticatedChunks.MAGIC) throw IOException("Invalid container")
            var position = 0L
            while (true) {
                guard()
                val offset = file.filePointer
                val length = file.readInt()
                if (length !in 0..AuthenticatedChunks.BLOCK || length.toLong() > size - position)
                    throw IOException("Invalid chunk")
                val next = file.filePointer + AuthenticatedChunks.NONCE + length + AuthenticatedChunks.TAG
                if (next > file.length()) throw IOException("Truncated chunk")
                if (length == 0) {
                    if (position != size || next != file.length()) throw IOException("Invalid final marker")
                    readChunk(Chunk(position, offset, 0), chunks.size).fill(0)
                    break
                }
                // Bound hostile tiny-chunk indexes; ordinary 64 KiB chunks support many hours.
                if (chunks.size >= 1_000_000) throw IOException("Too many chunks")
                chunks.add(Chunk(position, offset, length))
                position += length
                file.seek(next)
            }
        } catch (e: Throwable) {
            file.close()
            throw e
        }
    }

    private fun readChunk(chunk: Chunk, ordinal: Int): ByteArray {
        file.seek(chunk.offset)
        if (file.readInt() != chunk.length) throw IOException("Changed chunk header")
        val nonce = ByteArray(AuthenticatedChunks.NONCE).also(file::readFully)
        val encrypted = ByteArray(chunk.length + AuthenticatedChunks.TAG).also(file::readFully)
        return AuthenticatedChunks.crypt(Cipher.DECRYPT_MODE, key, nonce,
            AuthenticatedChunks.aad(context, ordinal.toLong(), chunk.length), encrypted, encrypted.size)
    }

    @Synchronized
    override fun readAt(position: Long, destination: ByteArray, offset: Int, length: Int): Int {
        check(!closed)
        require(position >= 0 && offset >= 0 && length >= 0 && offset <= destination.size - length)
        guard()
        if (length == 0) return 0
        if (position >= size) return -1
        val index = chunks.binarySearchBy(position) { it.position }.let { if (it >= 0) it else -it - 2 }
        val chunk = chunks[index]
        if (index != cached) {
            clear.fill(0)
            cached = -1
            clear = readChunk(chunk,index)
            cached = index
        }
        guard()
        val start = (position - chunk.position).toInt()
        val count = minOf(length, chunk.length - start)
        clear.copyInto(destination,offset,start,start+count)
        return count
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        clear.fill(0)
        clear = ByteArray(0)
        chunks.clear()
        file.close()
    }
}
