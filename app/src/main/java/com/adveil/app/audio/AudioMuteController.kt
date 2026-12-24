package com.adveil.app.audio

import android.content.Context
import android.media.AudioManager
import android.os.Build

/**
 * Idempotent media audio (`STREAM_MUSIC`) mute/restore controller.
 *
 * Captures the user's pre-ad mute state and volume level, mutes silently (`flags = 0` so no
 * system volume UI appears), and restores the exact prior state when the ad ends or the service
 * tears down. If the device was already muted or at minimum volume before the ad began, restore
 * preserves that silent state.
 */
class AudioMuteController(
    private val audioManager: AudioManager
) {
    private var activeMuteSession: Boolean = false
    private var wasAlreadyMuted: Boolean = false
    private var savedVolume: Int = 0
    private var usedVolumeZeroFallback: Boolean = false

    val isMutedByController: Boolean
        get() = activeMuteSession

    fun muteIfNeeded() {
        if (activeMuteSession) return
        try {
            if (audioManager.isVolumeFixed) return

            val minVol = getMinMusicVolume()
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val alreadyMuted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC) || currentVol <= minVol

            wasAlreadyMuted = alreadyMuted
            savedVolume = currentVol
            usedVolumeZeroFallback = false
            activeMuteSession = true

            if (!alreadyMuted) {
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_MUTE,
                    0
                )
                // Fallback for devices/ROMs where ADJUST_MUTE does not silence immediately
                if (!audioManager.isStreamMute(AudioManager.STREAM_MUSIC) &&
                    audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) > minVol
                ) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, minVol, 0)
                    usedVolumeZeroFallback = true
                }
            }
        } catch (_: Throwable) {
            // Protect AccessibilityService from OEM/DND SecurityExceptions
        }
    }

    fun restoreIfNeeded() {
        if (!activeMuteSession) return
        val shouldUnmute = !wasAlreadyMuted
        val targetVolume = savedVolume
        val restoreViaSetVolume = usedVolumeZeroFallback

        activeMuteSession = false
        wasAlreadyMuted = false
        savedVolume = 0
        usedVolumeZeroFallback = false

        if (!shouldUnmute) return

        try {
            if (audioManager.isVolumeFixed) return

            audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_UNMUTE,
                0
            )

            val minVol = getMinMusicVolume()
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                .coerceAtLeast(minVol)
            val clampedTarget = targetVolume.coerceIn(minVol, maxVol)
            val currentAfterUnmute = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (restoreViaSetVolume || currentAfterUnmute != clampedTarget) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clampedTarget, 0)
            }
        } catch (_: Throwable) {
            // Protect AccessibilityService from OEM/DND SecurityExceptions
        }
    }

    private fun getMinMusicVolume(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(0)
            } catch (_: Throwable) {
                0
            }
        } else {
            0
        }
    }

    companion object {
        fun from(context: Context): AudioMuteController {
            val appContext = context.applicationContext ?: context
            val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            return AudioMuteController(audioManager)
        }
    }
}
