package com.shieldstream.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SeekTargetTest {
    @Test
    fun `going forward stops just before the end`() = assertEquals(95_000L, seekTarget(80_000L, 60_000L, 100_000L))

    @Test
    fun `going back stops at the start`() = assertEquals(0L, seekTarget(5_000L, -10_000L, 100_000L))

    @Test
    fun `forward at the very end does not go back`() = assertEquals(98_000L, seekTarget(98_000L, 10_000L, 100_000L))

    @Test
    fun `unknown duration still seeks`() = assertEquals(15_000L, seekTarget(5_000L, 10_000L, -1L))
}
