package com.shieldstream.tv.player

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DecoderMemoryTest {
    private val mib = 1024L * 1024

    private fun format(width: Int, height: Int, codecs: String? = null, hdr: Boolean = false) = Format.Builder()
        .setWidth(width).setHeight(height).setCodecs(codecs)
        .setColorInfo(if (hdr) ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build() else null)
        .build()

    @Test
    fun `a 4K HDR decoder needs about what was measured on the Shield`() {
        val bytes = DecoderMemory.bytesFor(format(3840, 2160, hdr = true))
        assertTrue("${bytes / mib} MB", bytes / mib in 320..360)
        assertEquals(bytes, DecoderMemory.bytesFor(format(3840, 2160, codecs = "hvc1.2.4.L153.B0")))
        assertEquals(bytes / 2, DecoderMemory.bytesFor(format(3840, 2160, codecs = "avc1.640033")))
        assertEquals(0L, DecoderMemory.bytesFor(null))
    }

    @Test
    fun `only video above 1080p borrows the decoder`() {
        assertTrue(VideoDecoderLoan.neededFor(format(3840, 1600)))
        assertTrue(VideoDecoderLoan.neededFor(format(2560, 1440)))
        assertFalse(VideoDecoderLoan.neededFor(format(1920, 1088)))
        assertFalse(VideoDecoderLoan.neededFor(null))
    }

    @Test
    fun `reads the free memory the kernel reports`() {
        assertEquals(851_348L * 1024, DecoderMemory.availableBytes("MemTotal:  3016708 kB\nMemFree:  271004 kB\nMemAvailable:   851348 kB\n"))
        assertNull(DecoderMemory.availableBytes("MemTotal:  3016708 kB\n"))
    }

    @Test
    fun `thumbnails are skipped when the system would start closing apps`() {
        val needed = DecoderMemory.bytesFor(format(3840, 2160, hdr = true))
        assertTrue(DecoderMemory.fits(needed, availableBytes = 700 * mib, thresholdBytes = 220 * mib))
        assertFalse(DecoderMemory.fits(needed, availableBytes = 440 * mib, thresholdBytes = 220 * mib))
    }
}
