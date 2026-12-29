package com.shieldstream.tv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRowOrderTest {
    private val rows = listOf("continue", "trakt_list_1", "trakt_list_2", "popular", "action")

    @Test fun `sin orden elegido no cambia nada`() = assertEquals(rows, HomeRowOrder.apply(rows, emptyList(), emptySet()) { it })

    @Test fun `ordena por grupos y oculta`() {
        val order = listOf("action", "trakt_lists", "continue", "popular")
        assertEquals(listOf("action", "trakt_list_1", "trakt_list_2", "continue"), HomeRowOrder.apply(rows, order, setOf("popular")) { it })
    }

    @Test fun `una fila nueva se queda junto a su vecina`() {
        assertEquals(listOf("c", "a", "b"), HomeRowOrder.arrange(listOf("a", "b", "c"), listOf("c", "a")))
        assertEquals(listOf("a", "c", "b"), HomeRowOrder.arrange(listOf("a", "b", "c"), listOf("c", "b")))
    }

    @Test fun `edad infantil`() {
        assertTrue(KidsAge.allows("7+", 7))
        assertTrue(KidsAge.allows("13+", 12))
        assertTrue(KidsAge.allows(null, 0))
        assertTrue(KidsAge.allows("TP", 0))
        assertFalse(KidsAge.allows("16+", 12))
        assertFalse(KidsAge.allows("7+", 0))
    }
}
