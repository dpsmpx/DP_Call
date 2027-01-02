// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import com.dpsmpx.dpcall.archive.SpeechPcmResampler
import com.dpsmpx.dpcall.archive.SeekableAudio
import java.io.IOException
import java.nio.ByteOrder
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException

/** MediaExtractor + MediaCodec over authenticated random access. Bounded PCM buffers;
 * no file containing unencrypted audio. Time is relative to decoded samples. */
internal object AndroidPcmDecoder {
    fun decode(audio: SeekableAudio, cancelled: () -> Boolean, startMs: Int = 0,
               phrase: PhraseWindow? = null, consume: (ShortArray,Int) -> Unit) {
        require(startMs >= 0 && (phrase == null || startMs == 0))
        val buffer = ShortArray(3200)
        var resampler:SpeechPcmResampler?=null
        var count=0
        var previousRate=0
        var previousChannels=0
        var decodedFrames=0L
        val emit:(Short)->Unit={ sample->
            buffer[count++]=sample
            if(count==buffer.size){
                if(cancelled())throw CancellationException("Decoding cancelled")
                consume(buffer,count)
                count=0
            }
        }
        try{
            decodeRaw(audio, cancelled, (phrase?.startMs ?: startMs.toLong()) * 1000L, phrase) {pcm,rate,channels,pts->
                if (startMs > 0 && decodedFrames == 0L) {
                    skipPreroll(pcm, rate, channels, pts, startMs)
                    if (!pcm.hasRemaining()) return@decodeRaw
                }
                if(resampler==null){
                    resampler=SpeechPcmResampler(rate)
                    previousRate=rate;previousChannels=channels
                }else if(rate!=previousRate||channels!=previousChannels)throw IOException("PCM format changed")
                val converter=requireNotNull(resampler)
                while(pcm.remaining()>=channels*2){
                    var sum=0
                    repeat(channels){sum+=pcm.short.toInt()}
                    if(decodedFrames%1024L==0L&&cancelled())throw CancellationException("Decoding cancelled")
                    converter.accept(sum/channels,emit)
                    decodedFrames++
                }
            }
            if(cancelled())throw CancellationException("Decoding cancelled")
            if(decodedFrames==0L)throw IOException("Empty audio")
            requireNotNull(resampler).finish(emit)
            if(cancelled())throw CancellationException("Decoding cancelled")
            if(count>0)consume(buffer,count)
        }finally{resampler?.clear();buffer.fill(0)}
    }

    /** Seek to a sync point and drop only frames before the requested position. */
    internal fun skipPreroll(pcm: ByteBuffer, rate: Int, channels: Int, ptsUs: Long, startMs: Int) {
        val target = startMs * 1000L
        require(ptsUs in maxOf(0, target - 2_000_000)..(target + 1_000_000L / rate))
        val first = (ptsUs * rate + 500_000L) / 1_000_000L
        val desired = (startMs.toLong() * rate + 999) / 1000
        val bytes = (desired - first).coerceAtLeast(0) * channels * 2
        pcm.position(pcm.position() + minOf(pcm.remaining().toLong(), bytes).toInt())
    }

    /** PCM16 native channels and timestamps; buffer valid only during the callback. */
    fun decodeRaw(audio:SeekableAudio,cancelled:()->Boolean,seekUs:Long=0,
        phrase: PhraseWindow? = null, consume:(ByteBuffer,Int,Int,Long)->Unit){
        val source=ArchiveMediaSource(audio)
        val extractor=MediaExtractor()
        var decoder:MediaCodec?=null
        try {
            if(cancelled())throw CancellationException("Decoding cancelled")
            extractor.setDataSource(source)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("No audio track")
            extractor.selectTrack(index)
            if (seekUs > 0) extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IOException("Missing audio MIME")
            val codec = MediaCodec.createDecoderByType(mime)
            decoder = codec
            format.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
            codec.configure(format,null,null,0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false
            var decodedFrames=0L
            var lastProgress = SystemClock.elapsedRealtime()
            while (!outputEnded) {
                if (cancelled()) throw CancellationException("Decoding cancelled")
                if (!inputEnded) {
                    val slot = codec.dequeueInputBuffer(10_000)
                    if (slot >= 0) {
                        val input = codec.getInputBuffer(slot) ?: throw IOException("Missing decoder buffer")
                        input.clear()
                        val size = extractor.readSampleData(input,0)
                        if (size < 0) {
                            codec.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(slot,0,size,extractor.sampleTime.coerceAtLeast(0),0)
                            extractor.advance()
                        }
                        lastProgress = SystemClock.elapsedRealtime()
                    }
                }
                val output = codec.dequeueOutputBuffer(info,10_000)
                if (output >= 0) {
                    try {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val fmt = codec.getOutputFormat(output)
                            val rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            val channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            val encoding = if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) fmt.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                            if (encoding != AudioFormat.ENCODING_PCM_16BIT || channels !in 1..8 || rate !in 4_000..192_000)
                                throw IOException("Unsupported decoded PCM")
                             val pcm = codec.getOutputBuffer(output) ?: throw IOException("Missing PCM output")
                            if(info.offset<0||info.size<0||info.offset>pcm.capacity()||
                                info.size>pcm.capacity()-info.offset)throw IOException("Invalid PCM buffer bounds")
                            pcm.limit(info.offset + info.size)
                            pcm.position(info.offset)
                            pcm.order(ByteOrder.LITTLE_ENDIAN)
                            if (pcm.remaining() % (channels*2) != 0) throw IOException("Incomplete PCM frame")
                            decodedFrames+=pcm.remaining()/(channels*2)
                            if(cancelled())throw CancellationException("Decoding cancelled")
                            phrase?.trim(pcm, rate, channels, info.presentationTimeUs)
                            if (pcm.hasRemaining()) consume(pcm,rate,channels,info.presentationTimeUs)
                            if (phrase?.complete == true) return
                            if(cancelled())throw CancellationException("Decoding cancelled")
                        }
                        outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally { codec.releaseOutputBuffer(output,false) }
                    lastProgress = SystemClock.elapsedRealtime()
                } else if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) lastProgress = SystemClock.elapsedRealtime()
                if (SystemClock.elapsedRealtime()-lastProgress > 30_000) throw IOException("Audio decoder stalled")
            }
            if (cancelled()) throw CancellationException("Decoding cancelled")
            if (phrase != null) throw IOException("Incomplete selected speech")
            if(decodedFrames==0L)throw IOException("Empty audio")
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
            source.close()
        }
    }
}
