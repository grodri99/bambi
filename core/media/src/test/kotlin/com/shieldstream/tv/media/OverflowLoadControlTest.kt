package com.shieldstream.tv.media

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class OverflowLoadControlTest {
    private fun control(hold: LoadHold = LoadHold()) = OverflowLoadControl(
        minBufferMs = 50_000,
        maxBufferMs = 80_000,
        bufferForPlaybackMs = 5_000,
        bufferForPlaybackAfterRebufferMs = 10_000,
        targetBufferBytes = 1024 * 1024,
        backBufferMs = 15_000,
        hardCapBytes = 2L * 1024 * 1024,
        hold = hold,
    )

    private fun buffered(seconds: Long) = LoadControl.Parameters(
        PlayerId.UNSET, Timeline.EMPTY, MediaSource.MediaPeriodId(Any()), 0L, seconds * 1_000_000, 1f, false, false, C.TIME_UNSET, C.TIME_UNSET,
    )

    @Test
    fun `while scrubbing it stops filling the buffer unless there is hardly any`() {
        val hold = LoadHold()
        val control = control(hold)
        control.onPrepared(PlayerId.UNSET)
        assertTrue(control.shouldContinueLoading(buffered(seconds = 20)))
        hold.held = true
        assertFalse(control.shouldContinueLoading(buffered(seconds = 20)))
        assertTrue(control.shouldContinueLoading(buffered(seconds = 2)))
        hold.held = false
        assertTrue(control.shouldContinueLoading(buffered(seconds = 20)))
    }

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
