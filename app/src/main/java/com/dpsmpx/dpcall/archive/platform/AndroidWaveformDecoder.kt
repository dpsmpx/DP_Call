// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.os.SystemClock
import com.dpsmpx.dpcall.archive.*
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CancellationException
import kotlin.math.abs

/** No plaintext temporary media. Native decoder shares the ASR source path but
 * emits actual PCM channels, not the ASR downmixed/resampled signal. */
internal object AndroidWaveformDecoder{
    private const val MAX_DECODE_MS=120_000L
    fun read(archive:AuthorizedArchive,record:ArchiveRecording,durationMs:Long,
        cancelled:()->Boolean):AudioWaveform{
        require(DecodedWaveformAccumulator.supportedDuration(durationMs))
        val started=SystemClock.elapsedRealtime()
        fun expired()=SystemClock.elapsedRealtime()-started>=MAX_DECODE_MS
        fun check(){
            if(cancelled())throw CancellationException("Waveform cancelled")
            if(expired())throw IOException("Waveform processing limit")
        }
        check()
        if(record.displayName.substringAfterLast('.',"").lowercase(Locale.ROOT)=="wav"&&
            record.byteCount<=PcmWaveform.MAX_DATA_BYTES+44){
            // Preserve the strict direct parser for ordinary PCM16 WAV. Unsupported
            // layouts may use the platform decoder; auth/IO errors never trigger fallback.
            val direct=try{archive.audioWaveform(record){check();false}}
                catch(_:IllegalArgumentException){null}
            if(direct!=null&&abs(direct.durationMs-durationMs)<=1L)return direct
        }
        val accumulator=DecodedWaveformAccumulator(durationMs,::check)
        return archive.withWaveformSource(record,{check();false}){source,guard->
            AndroidPcmDecoder.decodeRaw(source,{guard();false}){pcm,rate,channels,pts->
                guard();accumulator.accept(pcm,rate,channels,pts)
            }
            guard();accumulator.finish()
        }
    }
}
