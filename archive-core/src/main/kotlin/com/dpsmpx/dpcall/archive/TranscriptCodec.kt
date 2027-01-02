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
        val version = when {
            value.originalWordTimings.isNotEmpty() -> 5
            value.originalTexts.isNotEmpty() -> 3
            value.diarization == null -> 1
            else -> 2
        }
        out.writeInt(version)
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
        if(version==3 || version==5)out.writeBoolean(value.diarization!=null)
        value.diarization?.let{run ->
            field(out,run.modelHash,MAX_FIELD)
            field(out,run.algorithm,MAX_FIELD)
            // One byte per recognized segment: original anonymous label + review flag.
            for(i in run.originalLabels.indices) {
                val label=run.originalLabels[i] ?: 0
                out.writeByte(label or (if(i in run.reviewed) 0x80 else 0))
            }
        }
        if(version==3 || version==5){
            out.writeInt(value.originalTexts.size)
            for((index,original) in value.originalTexts.toSortedMap()){
                out.writeInt(index);field(out,original,MAX_TEXT)
            }
        }
        if (version == 5) {
            out.writeInt(value.originalWordTimings.size)
            for ((index, words) in value.originalWordTimings.toSortedMap()) {
                out.writeInt(index)
                out.writeShort(words.size)
                for (word in words) {
                    out.writeShort(word.from)
                    out.writeShort(word.until - 1)
                    out.writeInt(word.startMs.toInt())
                    out.writeInt(word.endMs.toInt())
                    out.writeShort(word.score ?: -1)
                }
            }
        }
        out.flush()
    }
    // A non-recursive v4 envelope contains exactly two single transcripts (v1-v3 or v5).
    // Keep the original aggregate size ceiling and the single-record encoding.
    fun writeVersions(value: TranscriptVersions, output: OutputStream, guard: () -> Unit) {
        if (value.previous != null) DataOutputStream(output).writeInt(4)
        write(value.active, output)
        value.previous?.let { guard(); write(it, output) }
    }

    fun read(input: InputStream): LocalTranscript = readVersions(input) {}.active

    fun readVersions(input: InputStream, guard: () -> Unit): TranscriptVersions {
        val data = DataInputStream(input)
        val version = data.readInt()
        val active = readOne(data, if (version == 4) data.readInt() else version)
        val previous = if (version == 4) {
            guard()
            readOne(data, data.readInt())
        } else null
        if (data.read() != -1) throw IOException("Trailing transcript data")
        return TranscriptVersions(active, previous)
    }

    private fun readOne(data: DataInputStream, version: Int): LocalTranscript {
        if(version !in 1..3 && version != 5) throw IOException("Unsupported transcript version")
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
        val diarization=if(version==2||(version==3||version==5)&&data.readBoolean()) {
            val hash=field(data,MAX_FIELD)
            val algorithm=field(data,MAX_FIELD)
            val originals=ArrayList<Int?>(count)
            val reviewed=HashSet<Int>()
            repeat(count){i ->
                val flags=data.readUnsignedByte()
                val label=flags and 0x7f
                if(label>SpeakerLabels.MAX_SPEAKERS) throw IOException("Invalid original speaker")
                originals.add(label.takeIf{it!=0})
                if(flags and 0x80 != 0) reviewed.add(i)
            }
            DiarizationRun(hash,algorithm,originals,reviewed)
        } else null
        val originals=HashMap<Int,String>()
        if(version==3 || version==5){
            val edited=data.readInt()
            if(edited !in 0..count || (version==3 && edited==0))throw IOException("Invalid correction count")
            repeat(edited){
                val index=data.readInt()
                if(index !in segments.indices||index in originals)throw IOException("Invalid correction index")
                val original=field(data,MAX_TEXT)
                if(!TranscriptCorrections.validText(original)||original==segments[index].text||!TranscriptCorrections.validText(segments[index].text))throw IOException("Invalid correction text")
                originals[index]=original
            }
        }
        val timings = if (version == 5) readWords(data, count) else emptyMap()
        return LocalTranscript(model, segments, diarization, originals, timings)
    }

    private fun readWords(data: DataInputStream, segments: Int): Map<Int, List<TranscriptWord>> {
        val rows = data.readInt()
        if (rows !in 1..segments) throw IOException("Invalid word timing count")
        val timings = linkedMapOf<Int, List<TranscriptWord>>()
        var remaining = TranscriptWord.MAX_TOTAL
        repeat(rows) {
            val index = data.readInt()
            val n = data.readUnsignedShort()
            if (index !in 0 until segments || index in timings ||
                n !in 1..minOf(remaining, TranscriptWord.MAX_PER_SEGMENT)) throw IOException("Invalid word timing row")
            remaining -= n
            timings[index] = List(n) {
                TranscriptWord(data.readUnsignedShort(), data.readUnsignedShort() + 1,
                    data.readInt().toLong(), data.readInt().toLong(), data.readShort().toInt().takeUnless { it == -1 })
            }
        }
        return timings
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
    /** Borrow the initialized portion only. The callback must consume it
     * synchronously and never retain the stream. Caller wipes in finally. */
    @Synchronized
    internal fun <T> withInput(block:(java.io.InputStream)->T):T=
        block(java.io.ByteArrayInputStream(buf,0,count))

    fun wipe() { buf.fill(0); reset() }
}
