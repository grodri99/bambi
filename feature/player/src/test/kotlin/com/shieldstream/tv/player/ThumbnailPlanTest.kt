package com.shieldstream.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToLong

class ThumbnailPlanTest {
    /** Dos horas con un fotograma clave cada cuatro segundos. */
    private val plan = ThumbnailPlan(7_200_000L) { ((it / 4_000.0).roundToLong() * 4_000L) }

    private fun runBackground(count: Int): List<Long> = List(count) { plan.nextInBackground()!!.also(plan::done) }

    @Test
    fun `what the bar shows goes first and in order`() {
        plan.wanted = listOf(600_000L, 610_000L, 590_000L)
        assertEquals(listOf(600_000L, 612_000L, 592_000L), List(3) { plan.nextWanted()!! })
        assertNull(plan.nextWanted())
    }

    @Test
    fun `two slots over the same keyframe are done once`() {
        val sparse = ThumbnailPlan(600_000L) { ((it / 60_000.0).roundToLong() * 60_000L) }
        sparse.wanted = listOf(60_000L, 70_000L, 50_000L)
        assertEquals(60_000L, sparse.nextWanted())
        assertNull(sparse.nextWanted())
    }

    @Test
    fun `background covers the whole film before going into detail`() {
        plan.positionMs = 3_600_000L
        val first = runBackground(13 + 24)
        // Lo siguiente que se va a ver y, después, una cada cinco minutos largos de punta a punta.
        assertTrue(first.take(13).all { it in 3_600_000L..3_724_000L })
        for (seconds in 0L..7_200L step 320) {
            assertTrue("segundo $seconds", plan.closestReady(seconds * 1_000L, 2_000L) != null)
        }
    }

    @Test
    fun `background ends and starts again as the film moves on`() {
        var last: Long?
        var count = 0
        do {
            last = plan.nextInBackground()
            last?.let(plan::done)
            count++
        } while (last != null && count < 2_000)
        assertNull(plan.nextInBackground())
        assertTrue("$count", count in 360..400)
        plan.positionMs = 1_810_000L
        assertTrue(plan.nextInBackground() != null)
    }

    @Test
    fun `a frame that cannot be decoded is not tried again but a network cut is`() {
        plan.wanted = listOf(100_000L)
        plan.failed(plan.nextWanted()!!)
        assertNull(plan.nextWanted())
        plan.wanted = listOf(200_000L)
        plan.dropped(plan.nextWanted()!!)
        assertEquals(200_000L, plan.nextWanted())
    }

    @Test
    fun `closest one never goes further than allowed`() {
        plan.done(100_000L)
        plan.done(160_000L)
        assertEquals(100_000L, plan.closestReady(120_000L, 60_000L))
        assertEquals(160_000L, plan.closestReady(140_000L, 60_000L))
        assertNull(plan.closestReady(120_000L, 5_000L))
        assertNull(plan.closestReady(300_000L, 60_000L))
    }
}
