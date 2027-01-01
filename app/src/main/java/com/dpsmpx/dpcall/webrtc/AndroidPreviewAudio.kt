// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Short foreground probe. Does not touch the live WebRTC factory, audio mode or route. */
internal class AndroidPreviewAudio(
    private val context: Context, private val permitted: () -> Boolean = { true }
) : PreviewAudio {
    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private suspend fun checkIdle() {
        currentCoroutineContext().ensureActive()
        check(permitted())
        check(CallManager.uiState.value.state == CallState.IDLE && !ManagedCallUiBridge.occupiesCallSession())
        check(manager.mode == AudioManager.MODE_NORMAL)
    }

    private suspend fun withFocus(block: suspend () -> Unit) = withContext(Dispatchers.IO) {
        checkIdle()
        val operation = currentCoroutineContext().job
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                if (change < 0) operation.cancel()
            }.build()
        check(manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        try {
            checkIdle()
            withTimeout(6500) { block() }
        } finally {
            manager.abandonAudioFocusRequest(request)
        }
    }

    private fun format(mask: Int) = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(PREVIEW_RATE)
        .setChannelMask(mask)
        .build()

    override suspend fun record(samples: ShortArray) = withFocus {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED) throw SecurityException()
        val minBytes = AudioRecord.getMinBufferSize(PREVIEW_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT)
        check(minBytes > 0)
        val recorder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(format(AudioFormat.CHANNEL_IN_MONO))
            .setBufferSizeInBytes(maxOf(minBytes, PREVIEW_RATE / 2))
            .build()
        try {
            checkIdle()
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            var cursor = 0
            while (cursor < samples.size) {
                checkIdle()
                val read = recorder.read(samples, cursor, samples.size - cursor, AudioRecord.READ_NON_BLOCKING)
                check(read >= 0)
                cursor += read
                if (read == 0) delay(10)
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    override suspend fun play(samples: ShortArray) = withFocus {
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format(AudioFormat.CHANNEL_OUT_MONO))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
        try {
            check(track.write(samples, 0, samples.size) == samples.size)
            checkIdle()
            track.play()
            while (track.playbackHeadPosition < samples.size) {
                checkIdle()
                delay(20)
            }
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }
}
