// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import com.dpsmpx.dpcall.archive.ArchiveRecording
import com.dpsmpx.dpcall.archive.AuthorizedArchive
import com.dpsmpx.dpcall.webrtc.RnnoiseWeights
import com.dpsmpx.dpcall.webrtc.SoundChannel
import kotlinx.coroutines.Job

/** Track the sound actually heard, including at non-default playback speeds. */
internal class PlaybackPump(
    private val guard: () -> Unit,
    private val write: (ShortArray, Int, Int) -> Int,
    private val head: () -> Long,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val waitForRoom: () -> Unit = { Thread.sleep(5) }
) {
    private var submitted = 0L

    private inline fun pump(done: (Long) -> Boolean) {
        var last = -1L
        var since = clock()
        while (true) {
            guard()
            val heard = head()
            if (done(heard)) return
            if (heard != last) {
                last = heard
                since = clock()
            }
            check(clock() - since < 5000) { "Playback stalled" }
            waitForRoom()
        }
    }

    fun accept(pcm: ShortArray, count: Int) {
        var offset = 0
        pump {
            val n = write(pcm, offset, count - offset)
            check(n in 0..(count - offset))
            submitted += n
            offset += n
            offset == count
        }
    }

    fun drain(startThreshold: Int = 0) {
        val audioFrames = submitted
        // Before Android 12 the fill threshold cannot be lowered. A short
        // remainder after a seek may otherwise never start playing.
        if (audioFrames in 1 until startThreshold.toLong() && head() == 0L) {
            val silence = ShortArray(1600)
            while (submitted < startThreshold) {
                accept(silence, minOf(silence.size, startThreshold - submitted.toInt()))
            }
        }
        pump { it >= audioFrames }
    }
}

/** A single position and profile. Seeking creates a new decoder and DSP history. */
internal class FilteredPlayback(private val startMs: Int) {
    @Volatile var positionMs = startMs
        private set
    var job: Job? = null
    private var output: AudioTrack? = null

    @Synchronized fun cancel() {
        job?.cancel()
        output?.let { track ->
            runCatching { track.pause() }
            runCatching { updatePosition(track) }
            runCatching { track.flush() }
        }
    }

    @Synchronized private fun updatePosition(track: AudioTrack): Long {
        val frames = track.playbackHeadPosition.toLong() and 0xffffffffL
        val at = (startMs + frames * 1000 / ArchiveSpeechFilter.RATE).coerceAtMost(Int.MAX_VALUE.toLong())
        positionMs = maxOf(positionMs, at.toInt())
        return frames
    }

    fun play(archive: AuthorizedArchive, record: ArchiveRecording, channel: SoundChannel,
             weights: RnnoiseWeights, session: Int, speed: Float, cancelled: () -> Boolean) {
        archive.withRecordingAudio(record, cancelled) { source, guard ->
            val rate = ArchiveSpeechFilter.RATE
            val mono = AudioFormat.CHANNEL_OUT_MONO
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val minBytes = AudioTrack.getMinBufferSize(rate, mono, encoding)
            check(minBytes > 0)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(encoding)
                    .setChannelMask(mono).build())
                .setBufferSizeInBytes(maxOf(minBytes, 9600))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .apply { if (session > 0) setSessionId(session) }
                .build()
            try {
                check(track.state == AudioTrack.STATE_INITIALIZED)
                if (Build.VERSION.SDK_INT >= 31) track.setStartThresholdInFrames(1)
                val sink = PlaybackPump(guard, { data, offset, count ->
                    track.write(data, offset, count, AudioTrack.WRITE_NON_BLOCKING)
                }, { updatePosition(track) })
                ArchiveSpeechFilter.open(channel, weights, true, guard, sink::accept).use { filter ->
                    synchronized(this) {
                        guard()
                        output = track
                        if (speed != 1f) track.playbackParams = track.playbackParams.setSpeed(speed)
                        track.play()
                    }
                    AndroidPcmDecoder.decode(source, cancelled, startMs, consume = filter::accept)
                    filter.finish()
                    sink.drain(if (Build.VERSION.SDK_INT < 31) track.bufferSizeInFrames else 0)
                }
            } finally {
                synchronized(this) { output = null }
                runCatching { track.pause() }
                runCatching { track.flush() }
                track.release()
            }
        }
    }
}
