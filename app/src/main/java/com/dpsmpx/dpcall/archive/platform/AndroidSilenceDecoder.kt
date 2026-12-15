// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.os.SystemClock
import com.dpsmpx.dpcall.archive.*
import java.io.IOException
import java.util.concurrent.CancellationException

internal object AndroidSilenceDecoder{
    fun read(archive:AuthorizedArchive,record:ArchiveRecording,durationMs:Long,cancelled:()->Boolean):SilenceMap{
        val start=SystemClock.elapsedRealtime()
        fun check(){
            if(cancelled())throw CancellationException("Silence scan cancelled")
            if(SystemClock.elapsedRealtime()-start>=120_000L)throw IOException("Silence scan limit")
        }
        if(record.displayName.endsWith(".wav",ignoreCase=true)){
            val direct=try{
                archive.withWaveformSource(record,{check();false}){source,guard->SilenceScan.wav(source,durationMs,guard)}
            }catch(_:IllegalArgumentException){null}
            if(direct!=null)return direct
        }
        val scan=SilenceScan(durationMs,::check)
        return archive.withWaveformSource(record,{check();false}){source,guard->
            AndroidPcmDecoder.decodeRaw(source,{guard();false}){pcm,rate,channels,pts->
                guard();scan.accept(pcm,rate,channels,pts)
            }
            guard();scan.finish()
        }
    }
}
