package com.adveil.app.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates a soft audible 440Hz test tone on [AudioAttributes.USAGE_MEDIA] (`STREAM_MUSIC`)
 * for the built-in Test Ad Simulator so users can verify AdVeil mutes media audio while hidden.
 * Fails gracefully when audio hardware is unavailable (e.g., headless JVM/Robolectric tests).
 */
class SimulatedTonePlayer {

    private var audioTrack: AudioTrack? = null
    @Volatile
    private var playing: Boolean = false

    val isPlaying: Boolean
        get() = playing

    fun start() {
        if (playing) return
        try {
            val sampleRate = 22050
            val durationSec = 1
            val numSamples = sampleRate * durationSec
            val samples = ShortArray(numSamples)
            val freqHz = 440.0
            for (i in 0 until numSamples) {
                val angle = 2.0 * PI * i * freqHz / sampleRate
                // Gentle volume (~25% amplitude) so it is clearly audible without being harsh
                samples[i] = (sin(angle) * Short.MAX_VALUE * 0.25).toInt().toShort()
            }

            val bufferSizeBytes = numSamples * 2
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSizeBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                return
            }

            track.write(samples, 0, samples.size)
            track.setLoopPoints(0, numSamples, -1)
            track.play()
            audioTrack = track
            playing = true
        } catch (_: Throwable) {
            stop()
        }
    }

    fun stop() {
        playing = false
        val track = audioTrack ?: return
        audioTrack = null
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.stop()
            }
        } catch (_: Throwable) {
            // Ignore
        }
        try {
            track.release()
        } catch (_: Throwable) {
            // Ignore
        }
    }
}
