// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc
import android.media.AudioFormat
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class RawMicCaptureRouterTest {
    @Test fun idleAndUnboundNeverDeliver(){
        val router=RawMicCaptureRouter{123L}
        var called=0
        val c=RawMicCaptureRouter.Consumer{_,_,_,_,_->called++}
        val pcm=ByteBuffer.allocateDirect(320)
        router.onData(AudioFormat.ENCODING_PCM_16BIT,1,16000,pcm)
        assertEquals(0,called)
        assertTrue(router.bind(c))
        router.onData(AudioFormat.ENCODING_PCM_16BIT,1,16000,pcm)
        assertEquals(1,called)
        router.unbind(c)
        router.onData(AudioFormat.ENCODING_PCM_16BIT,1,16000,pcm)
        assertEquals(1,called)
    }
    @Test fun exactFrameMetadataAndNativeBufferView(){
        val router=RawMicCaptureRouter{123L}
        val pcm=ByteBuffer.allocateDirect(324).apply{position(4)}
        router.bind(RawMicCaptureRouter.Consumer{ts,rate,ch,frames,view->
            assertEquals(123L,ts);assertEquals(16000,rate);assertEquals(1,ch)
            assertEquals(160,frames);assertSame(pcm,view);assertEquals(4,view.position())
        })
        router.onData(AudioFormat.ENCODING_PCM_16BIT,1,16000,pcm)
        assertEquals(4,pcm.position())
    }
    @Test fun wrongOwnerCannotUnbindAndMalformedFramesAreIgnored(){
        val router=RawMicCaptureRouter{0L}
        var called=0
        val c=RawMicCaptureRouter.Consumer{_,_,_,_,_->called++}
        val other=RawMicCaptureRouter.Consumer{_,_,_,_,_->error("stale")}
        assertTrue(router.bind(c));assertFalse(router.bind(other));router.unbind(other)
        router.onData(0,1,16000,ByteBuffer.allocate(320))
        router.onData(AudioFormat.ENCODING_PCM_16BIT,3,16000,ByteBuffer.allocate(320))
        router.onData(AudioFormat.ENCODING_PCM_16BIT,1,16000,ByteBuffer.allocate(321))
        router.onData(AudioFormat.ENCODING_PCM_16BIT,1,16000,ByteBuffer.allocate(641))
        assertEquals(0,called)
        router.onData(AudioFormat.ENCODING_PCM_16BIT,1,16000,ByteBuffer.allocate(320))
        assertEquals(1,called)
    }
}
