package com.shieldstream.tv.media

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@UnstableApi
class OverflowLoadControlTest {
    private fun control() = OverflowLoadControl(
        minBufferMs = 50_000,
        maxBufferMs = 80_000,
        bufferForPlaybackMs = 5_000,
        bufferForPlaybackAfterRebufferMs = 10_000,
        targetBufferBytes = 1024 * 1024,
        backBufferMs = 15_000,
        hardCapBytes = 2L * 1024 * 1024,
    )

    @Test
    fun `everything ExoPlayer asks at creation is answered like DefaultLoadControl`() {
        val control = control()
        // Lo que ExoPlayer llama al crearse: con un envoltorio de Kotlin («by») esto lanzaba «not implemented».
        assertEquals(15_000_000L, control.getBackBufferDurationUs(PlayerId.UNSET))
        assertFalse(control.retainBackBufferFromKeyframe(PlayerId.UNSET))
        control.onPrepared(PlayerId.UNSET)
        control.onStopped(PlayerId.UNSET)
        control.onReleased(PlayerId.UNSET)
    }
}
