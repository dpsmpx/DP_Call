// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test
import org.webrtc.AudioTrack
import org.webrtc.AudioTrackSink
import org.webrtc.audio.JavaAudioDeviceModule
import org.webrtc.audio.AudioRecordDataCallback

/** Compile and verify against the exact resolved AAR, without initializing JNI. */
class RecordingPcmApiTest {
    @Test fun remoteTrackHasAttachDetachAndPcmCallback(){
        assertNotNull(AudioTrack::class.java.getMethod("addSink",AudioTrackSink::class.java))
        assertNotNull(AudioTrack::class.java.getMethod("removeSink",AudioTrackSink::class.java))
        assertNotNull(AudioTrackSink::class.java.getMethod("onData",ByteBuffer::class.java,
            Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,Long::class.javaPrimitiveType))
    }
    @Test fun microphoneHasRawBufferAndSamplesCallbacks(){
        val builder=JavaAudioDeviceModule.Builder::class.java
        assertNotNull(builder.getMethod("setAudioRecordDataCallback",AudioRecordDataCallback::class.java))
        assertNotNull(builder.getMethod("setSamplesReadyCallback",JavaAudioDeviceModule.SamplesReadyCallback::class.java))
    }
}
