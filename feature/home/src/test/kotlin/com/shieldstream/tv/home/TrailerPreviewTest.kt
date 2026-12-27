package com.shieldstream.tv.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reglas del reproductor que no necesitan un TV: la URL del embed (muda, sin controles) y la caja 16:9
 * que recorta el vídeo como `ContentScale.Crop`.
 */
class TrailerPreviewTest {

    private val ratio = 16f / 9f

    @Test
    fun `trailer page autoplays muted without controls and loops the same video`() {
        val html = trailerHtml("abc123")
        assertTrue(html.contains("videoId: 'abc123'"))
        assertTrue(html.contains("autoplay:1, mute:1, controls:0"))
        assertTrue(html.contains("loop:1, playlist:'abc123'"))
        assertTrue(html.contains("origin:'$TrailerOrigin'"))
        assertTrue(html.contains("https://www.youtube.com/iframe_api"))
        assertFalse(html.contains("cc_load_policy:1"))
    }

    @Test
    fun `wide billboard grows in height and crops top and bottom`() {
        val (width, height) = coverSize(1920.dp, 720.dp)
        assertEquals(1920f, width.value, 0.01f)
        assertEquals(1080f, height.value, 0.01f)
        assertCovers(1920.dp, 720.dp)
    }

    @Test
    fun `narrow billboard grows in width and crops the sides`() {
        val (width, height) = coverSize(800.dp, 900.dp)
        assertEquals(1600f, width.value, 0.01f)
        assertEquals(900f, height.value, 0.01f)
        assertCovers(800.dp, 900.dp)
    }

    @Test
    fun `square billboard grows in width and keeps 16 by 9`() {
        val (width, height) = coverSize(1000.dp, 1000.dp)

        assertEquals(1000f * ratio, width.value, 0.01f)
        assertEquals(1000f, height.value, 0.01f)
        assertCovers(1000.dp, 1000.dp)
    }

    @Test
    fun `exact 16 by 9 box is not changed`() {
        val (width, height) = coverSize(1920.dp, 1080.dp)

        assertEquals(1920f, width.value, 0.01f)
        assertEquals(1080f, height.value, 0.01f)
    }

    @Test
    fun `key is sanitised before going into the trailer page`() {
        val html = trailerHtml("ab&c?d/e f#g'x")

        // Solo letras, números, `-` y `_`: la clave no puede salirse de la cadena de JavaScript.
        assertTrue(html.contains("videoId: 'abcdefgx'"))
        assertFalse(html.contains("&c?"))
        assertTrue(trailerHtml("ab-c_D123").contains("videoId: 'ab-c_D123'"))
    }

    @Test
    fun `playback probe mutes and reports whether the video is running`() {
        assertTrue(PlaybackProbe.contains("p.mute()"))
        assertTrue(PlaybackProbe.contains("p.playVideo()"))
        assertTrue(PlaybackProbe.contains("getPlayerState()===1"))
        assertTrue(PlaybackProbe.contains("'yes'"))
        assertTrue(PlaybackProbe.contains("'no'"))
        assertTrue(PlaybackProbe.contains("getCurrentTime()>=4"))
        assertEquals(40, ProbeAttempts)
        assertEquals(400L, ProbeIntervalMs)
    }

    /** El vídeo tiene que cubrir el hueco entero y mantener 16:9 exacto (nunca dejar bandas). */
    private fun assertCovers(width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp) {
        val (coverWidth, coverHeight) = coverSize(width, height)
        assertTrue("el vídeo deja hueco a los lados", coverWidth.value >= width.value - 0.01f)
        assertTrue("el vídeo deja hueco arriba/abajo", coverHeight.value >= height.value - 0.01f)
        assertEquals(ratio, coverWidth.value / coverHeight.value, 0.001f)
    }
}
