package com.shieldstream.tv.ui.component

import android.graphics.Bitmap
import android.graphics.Color
import coil.size.Size
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SmoothImageTest {
    /** Rayas de un píxel: saltándose píxeles saldría blanco o negro; mirándolos todos, gris. */
    private fun stripes(width: Int, height: Int) = Bitmap.createBitmap(
        IntArray(width * height) { if (it % width % 2 == 0) Color.WHITE else Color.BLACK },
        width,
        height,
        Bitmap.Config.ARGB_8888,
    )

    @Test
    fun `downscaling takes every pixel into account`() = runBlocking {
        val small = SmoothDownscale(52).transform(stripes(320, 320), Size.ORIGINAL)
        assertEquals(52, small.width)
        assertEquals(52, small.height)
        for (x in 4 until 48) assertTrue("pixel $x", Color.red(small.getPixel(x, 26)) in 100..156)
    }

    @Test
    fun `keeps the proportions and never enlarges`() = runBlocking {
        val wide = SmoothDownscale(50).transform(stripes(400, 200), Size.ORIGINAL)
        assertEquals(100 to 50, wide.width to wide.height)
        val tiny = stripes(20, 20)
        assertSame(tiny, SmoothDownscale(50).transform(tiny, Size.ORIGINAL))
    }
}
