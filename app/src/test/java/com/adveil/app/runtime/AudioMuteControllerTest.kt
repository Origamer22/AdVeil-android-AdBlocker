package com.adveil.app.runtime

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import com.adveil.app.audio.AudioMuteController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AudioMuteControllerTest {

    private lateinit var audioManager: AudioManager
    private lateinit var controller: AudioMuteController

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 8, 0)
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
        controller = AudioMuteController(audioManager)
    }

    @Test
    fun muteAndRestorePreservesExactPriorVolume() {
        assertEquals(8, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertFalse(controller.isMutedByController)

        controller.muteIfNeeded()
        assertTrue(controller.isMutedByController)
        assertTrue(
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC) ||
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        )

        controller.restoreIfNeeded()
        assertFalse(controller.isMutedByController)
        assertFalse(audioManager.isStreamMute(AudioManager.STREAM_MUSIC))
        assertEquals(8, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun preExistingZeroVolumeOrMuteIsNotUnmutedOnRestore() {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)

        controller.muteIfNeeded()
        assertTrue(controller.isMutedByController)

        controller.restoreIfNeeded()
        assertFalse(controller.isMutedByController)
        assertEquals(0, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun doubleMuteAndDoubleRestoreAreIdempotent() {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 6, 0)

        controller.muteIfNeeded()
        controller.muteIfNeeded()
        assertTrue(controller.isMutedByController)

        controller.restoreIfNeeded()
        assertFalse(controller.isMutedByController)
        assertEquals(6, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))

        // Second restore should be a safe no-op even if user later changed volume
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 10, 0)
        controller.restoreIfNeeded()
        assertEquals(10, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }
}
