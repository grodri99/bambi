package com.shieldstream.tv.ui.component

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleLogoTest {
    private val clear = 0x00000000
    private val black = 0xFF050505.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val red = 0xFFE50914.toInt()

    @Test
    fun `only logos that are almost all dark turn white`() {
        assertTrue(isDarkLogo(IntArray(100) { if (it < 60) clear else black }))
        assertFalse(isDarkLogo(IntArray(100) { if (it < 60) clear else white }))
        assertFalse(isDarkLogo(IntArray(100) { if (it % 2 == 0) black else red }))
        assertFalse(isDarkLogo(IntArray(100) { red }))
        assertTrue(isDarkLogo(IntArray(100) { 0xFF46556B.toInt() }))
        assertFalse(isDarkLogo(IntArray(100) { clear }))
    }
}
