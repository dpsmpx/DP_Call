// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import android.media.AudioFormat
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference

/** Idle ADM callback is inert. Scoped owner must stop pump before detaching. */
internal class RawMicCaptureRouter(private val elapsedNanos:()->Long) {
    fun interface Consumer {
        fun accept(timestampNanos:Long,rate:Int,channels:Int,frames:Int,pcm:ByteBuffer)
    }
    private val current=AtomicReference<Consumer?>()
    fun bind(consumer:Consumer):Boolean=current.compareAndSet(null,consumer)
    fun unbind(consumer:Consumer){current.compareAndSet(consumer,null)}
    fun onData(format:Int,channels:Int,rate:Int,pcm:ByteBuffer){
        val consumer=current.get() ?: return
        if(format!=AudioFormat.ENCODING_PCM_16BIT || channels !in 1..2 || rate !in 8000..48000)return
        val stride=channels*2
        val bytes=pcm.remaining()
        if(bytes%stride!=0)return
        val frames=bytes/stride
        if(frames !in 1..rate/50)return
        consumer.accept(elapsedNanos(),rate,channels,frames,pcm)
    }
}
