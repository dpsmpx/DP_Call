// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Bounded versioned binary format; never written to disk without archive encryption. */
internal object TranscriptCodec {
    const val MAX_BYTES = 32 * 1024 * 1024
    private const val MAX_SEGMENTS = 200_000
    private const val MAX_TEXT = 64 * 1024
    private const val MAX_FIELD = 4096
    fun write(value: LocalTranscript, output: OutputStream) {
        require(value.segments.size <= MAX_SEGMENTS)
        val out = DataOutputStream(output)
        out.writeInt(1)
        with(value.model) {
            for (value in listOf(id,revision,backend,license,sha256,language)) field(out,value,MAX_FIELD)
            out.writeLong(bytes)
        }
        out.writeInt(value.segments.size)
        for (segment in value.segments) {
            out.writeLong(segment.startMs)
            out.writeLong(segment.endMs)
            field(out,segment.text,MAX_TEXT)
            out.writeBoolean(segment.speaker != null)
            segment.speaker?.let { field(out,it,MAX_FIELD) }
        }
        out.flush()
    }
    fun read(input: InputStream): LocalTranscript {
        val data = DataInputStream(input)
        if (data.readInt() != 1) throw IOException("Unsupported transcript version")
        val id = field(data,MAX_FIELD)
        val revision = field(data,MAX_FIELD)
        val backend = field(data,MAX_FIELD)
        val license = field(data,MAX_FIELD)
        val hash = field(data,MAX_FIELD)
        val language = field(data,MAX_FIELD)
        val model = AsrModel(id,revision,backend,license,hash,data.readLong(),language)
        val count = data.readInt()
        if (count !in 0..MAX_SEGMENTS) throw IOException("Invalid segment count")
        val segments = ArrayList<TranscriptSegment>(count)
        repeat(count) {
            val start = data.readLong()
            val end = data.readLong()
            val text = field(data,MAX_TEXT)
            val speaker = if (data.readBoolean()) field(data,MAX_FIELD) else null
            segments.add(TranscriptSegment(start,end,text,speaker))
        }
        if (data.read() != -1) throw IOException("Trailing transcript data")
        return LocalTranscript(model,segments)
    }
    private fun field(out: DataOutputStream, value: String, max: Int) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= max)
        out.writeInt(bytes.size)
        out.write(bytes)
    }
    private fun field(input: DataInputStream, max: Int): String {
        val size = input.readInt()
        if (size !in 0..max) throw IOException("Invalid transcript field length")
        val bytes = ByteArray(size).also(input::readFully)
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } finally { bytes.fill(0) }
    }
}

/** Limit encoding allocations before any bytes are published. */
internal class BoundedBytes(private val limit: Int) : java.io.ByteArrayOutputStream() {
    @Synchronized override fun write(b: Int) {
        if (count >= limit) throw IOException("Transcript exceeds supported size")
        super.write(b)
    }
    @Synchronized override fun write(b: ByteArray, off: Int, len: Int) {
        if (len > limit - count) throw IOException("Transcript exceeds supported size")
        super.write(b,off,len)
    }
    fun wipe() { buf.fill(0); reset() }
}
