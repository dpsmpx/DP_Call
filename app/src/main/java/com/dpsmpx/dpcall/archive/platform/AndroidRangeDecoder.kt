// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.os.SystemClock
import com.dpsmpx.dpcall.archive.*
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CancellationException

/** Two independent authenticated passes; no plaintext temporary file.
 * First validates exact frame coverage. Second streams and compares its digest. */
internal object AndroidRangeDecoder{
    private class Complete:RuntimeException(null,null,false,false)
    private const val DEADLINE_MS=120_000L

    private fun pass(archive:AuthorizedArchive,plan:RangeExportPlan,output:OutputStream?,
        cancelled:()->Boolean,expected:DecodedRangePcm.Result?=null):DecodedRangePcm.Result{
        val started=SystemClock.elapsedRealtime()
        fun check(){
            if(cancelled())throw CancellationException("Range export cancelled")
            if(SystemClock.elapsedRealtime()-started>=DEADLINE_MS)throw IOException("Decoder time limit")
        }
        return archive.withDecodedRangeSource(plan,{check();false}){source,guard->
            DecodedRangePcm(plan.range,output,guard).use{collector->
                try{
                    AndroidPcmDecoder.decodeRaw(source,{guard();false}){pcm,rate,channels,pts->
                        if(expected!=null)require(rate==expected.rate&&channels==expected.channels){"Decoded format changed"}
                        collector.accept(pcm,rate,channels,pts)
                        if(collector.complete)throw Complete()
                    }
                }catch(_:Complete){guard()}
                collector.finish()
            }
        }
    }

    fun write(archive:AuthorizedArchive,plan:RangeExportPlan,open:()->OutputStream,cancelled:()->Boolean){
        val expected=pass(archive,plan,null,cancelled)
        if(cancelled()||!archive.isAuthorized())throw CancellationException("Range export cancelled")
        open().use{out->
            if(cancelled()||!archive.isAuthorized())throw CancellationException("Range export cancelled")
            out.write(expected.wavHeader())
            val actual=pass(archive,plan,out,cancelled,expected)
            require(actual==expected){"Decoded range changed"}
            if(cancelled()||!archive.isAuthorized())throw CancellationException("Range export cancelled")
            out.flush()
        }
    }
}
