package com.shieldstream.tv.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRankingTest {

    @Test
    fun `partial last word puts the prefix match first`() {
        val tokens = SearchRanking.tokens("los mi")
        val ranked = SearchRanking.rank(
            listOf("Los novios de mi madre", "Mi vida", "Los Minions", "Los miserables"),
            tokens,
        ) { it }
        assertEquals(listOf("Los Minions", "Los miserables", "Los novios de mi madre", "Mi vida"), ranked)
    }

    @Test
    fun `accents and punctuation do not matter`() {
        val tokens = SearchRanking.tokens("pokemon: el")
        assertTrue(SearchRanking.score("Pokémon: El poder de uno", tokens) == 4)
    }

    @Test
    fun `words matched later in the title still count`() {
        val tokens = SearchRanking.tokens("rey le")
        assertEquals(2, SearchRanking.score("El rey león", tokens))
        assertEquals(0, SearchRanking.score("Toy Story", tokens))
    }
}
