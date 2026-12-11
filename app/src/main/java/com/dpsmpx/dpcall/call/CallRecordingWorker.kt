// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

import com.dpsmpx.dpcall.archive.RecordingPump
import com.dpsmpx.dpcall.archive.RecordingDiagnostics
import kotlinx.coroutines.*
import java.util.UUID

/** Control thread owns attachment/stop; IO dispatcher owns all journal operations.
 * Never cancel the worker on call teardown: stop synchronously, then let it
 * finalize already-authorized written frames on its sole IO owner.
 */
internal class CallRecordingWorker(private val scope:CoroutineScope,
    private val pump:RecordingPump,private val clock:()->Long,
    private val onActive:()->Unit,
    private val onStopping:()->Unit,
    private val onDiagnostics:(RecordingDiagnostics)->Unit,
    private val onFinished:(UUID?,Boolean)->Unit) {
    private var job:Job?=null
    private var stopped=false
    private var active=false
    private val issued=clock()
    fun start(){
        check(job==null)
        job=scope.launch {
            var id:UUID?=null
            var failed=false
            var lastLocal=issued;var lastRemote=issued
            var localCount=0L;var remoteCount=0L
            var lastReport=issued
            try {
                while(!stopped){
                    val now=clock()
                    if(now<issued || !pump.isAccepting())break
                    val counts=withContext(Dispatchers.IO){
                        pump.pump()
                        pump.laneCounts()
                    }
                    if(counts.first!=localCount){localCount=counts.first;lastLocal=now}
                    if(counts.second!=remoteCount){remoteCount=counts.second;lastRemote=now}
                    if(now-lastReport>=1000){
                        onDiagnostics(RecordingDiagnostics((now-issued).coerceAtLeast(0),localCount,remoteCount,pump.droppedFrames()))
                        lastReport=now
                    }
                    if(!stopped && pump.isAccepting() && localCount>0 && remoteCount>0 && !active){
                        active=true;onActive()
                    }
                    // If one native direction never arrives, do not claim a working recorder.
                    if(!stopped && pump.isAccepting() && (now-lastLocal>=5_000 || now-lastRemote>=5_000)){failed=true;break}
                    delay(40)
                }
                stop()
                onStopping()
                id=withContext(Dispatchers.IO){
                    if(active && pump.writtenFrames()>0) pump.finish() else {pump.close();null}
                }
            }catch(e:CancellationException){failed=true;throw e}
            catch(_:Exception){failed=true}
            finally {
                stop()
                onStopping()
                withContext(NonCancellable+Dispatchers.IO){runCatching{pump.close()}}
                onDiagnostics(RecordingDiagnostics((clock()-issued).coerceAtLeast(0),localCount,remoteCount,pump.droppedFrames()))
                onFinished(id,failed || pump.droppedFrames()>0)
            }
        }
    }
    fun stop(){
        stopped=true
        pump.stopAccepting()
    }
}
