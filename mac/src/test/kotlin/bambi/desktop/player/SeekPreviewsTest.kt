package bambi.desktop.player

import androidx.compose.ui.graphics.ImageBitmap
import bambi.desktop.engine.Thumbnailer
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*

/** Saca imágenes de mentira; [gate] deja pararlo a mitad de una. */
class FakeThumbnailer(val url: String, private val result: (Long) -> ImageBitmap? = { ImageBitmap(2, 2) }) : Thumbnailer {
    val grabbed: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    @Volatile var closed = false
    @Volatile var gate: CountDownLatch? = null
    override fun grab(timeMs: Long, cancelled: () -> Boolean): ImageBitmap? {
        grabbed += timeMs
        gate?.let { g -> while (!g.await(5, TimeUnit.MILLISECONDS)) if (cancelled()) return null }
        return result(timeMs)
    }
    override fun close() { closed = true }
}

class SeekPreviewsTest {
    private val opened: MutableList<FakeThumbnailer> = Collections.synchronizedList(mutableListOf())
    private var previews: SeekPreviews? = null

    private fun previews(idleMs: Long = 20_000, make: (String) -> FakeThumbnailer = { FakeThumbnailer(it) }) =
        SeekPreviews("u1", idleMs) { url -> make(url).also { opened += it } }.also { previews = it }

    @AfterTest fun close() { previews?.close() }

    private fun until(what: String, cond: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!cond()) { check(System.nanoTime() < end) { "no llegó: $what" }; Thread.sleep(2) }
    }

    @Test fun nothing_is_opened_until_asked() {
        previews(); Thread.sleep(50)
        assertTrue(opened.isEmpty())
    }

    @Test fun serves_in_order_and_the_closest_meanwhile() {
        val p = previews()
        p.want(listOf(100_000, 110_000, 90_000))
        until("tres") { p.version == 3 }
        assertEquals(listOf(100_000L, 110_000L, 90_000L), opened.single().grabbed.toList())
        assertTrue(p.image(101_000, 0)!!.exact)
        assertFalse(p.image(150_000, 60_000)!!.exact)
        assertNull(p.image(150_000, 6_000))
        // Las que ya están no se vuelven a pedir.
        p.want(listOf(100_000)); Thread.sleep(50)
        assertEquals(3, opened.single().grabbed.size)
    }

    @Test fun closes_the_video_when_idle_and_keeps_the_images() {
        val p = previews(idleMs = 40)
        p.want(listOf(0)); until("una") { p.version == 1 }
        until("cerrado") { opened[0].closed }
        assertNotNull(p.image(0, 0))
        p.want(listOf(10_000)); until("otra") { p.version == 2 }
        assertEquals(2, opened.size)
    }

    @Test fun a_slow_one_is_dropped_only_when_nobody_looks_at_it() {
        val p = previews { url -> FakeThumbnailer(url).also { it.gate = CountDownLatch(1) } }
        p.want(listOf(50_000)); until("empezada") { opened.size == 1 && opened[0].grabbed.size == 1 }
        p.want(listOf(200_000))
        until("pasa a la otra") { opened[0].grabbed.size == 2 }
        opened[0].gate!!.countDown()
        until("llega la otra") { p.version == 1 }
        assertTrue(p.image(200_000, 0)!!.exact)
        assertNull(p.image(50_000, 0))
    }

    @Test fun gives_up_on_a_video_that_cannot_be_opened_until_the_link_changes() {
        val p = previews { url -> FakeThumbnailer(url) { if (url == "u1") error("no abre") else ImageBitmap(2, 2) } }
        p.want(listOf(0)); until("roto") { p.broken }
        assertEquals(3, opened.size); assertTrue(opened.all { it.closed })
        p.want(listOf(10_000)); Thread.sleep(50); assertEquals(3, opened.size)
        p.renew("u2"); assertFalse(p.broken)
        p.want(listOf(10_000)); until("con el nuevo") { p.version == 1 }
        assertEquals("u2", opened.last().url)
    }

    @Test fun waits_while_the_video_is_buffering() {
        val p = previews(); p.hold(true)
        p.want(listOf(0)); Thread.sleep(80); assertTrue(opened.isEmpty())
        p.hold(false); until("sigue") { p.version == 1 }
    }

    @Test fun close_stops_even_in_the_middle() {
        val p = previews { url -> FakeThumbnailer(url).also { it.gate = CountDownLatch(1) } }
        p.want(listOf(0)); until("empezada") { opened.size == 1 && opened[0].grabbed.size == 1 }
        p.close(); until("cerrado") { opened[0].closed }
        p.want(listOf(10_000)); Thread.sleep(50); assertEquals(1, opened.size)
    }

    @Test fun old_images_are_released() {
        val p = previews()
        for (i in 0 until 200) { p.want(listOf(i * PREVIEW_SLOT_MS)); until("la $i") { p.version == i + 1 } }
        assertNull(p.image(0, 0)); assertNotNull(p.image(199 * PREVIEW_SLOT_MS, 0))
    }
}
