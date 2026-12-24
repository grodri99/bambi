package com.shieldstream.tv.domain

import java.text.Normalizer

/**
 * Orden de resultados del buscador mientras se escribe: lo que empieza como lo escrito va primero ("los mi" →
 * "Los Minions" antes que "Los novios de mi madre"), y dentro de cada nivel se respeta el orden de TMDB.
 */
object SearchRanking {
    /** Una última palabra más corta que esto se trata como «a medias». */
    const val PARTIAL_WORD_MAX = 5
    const val COMPLETION_PAGES = 3

    fun tokens(text: String): List<String> = normalize(text).split(' ').filter { it.isNotBlank() }

    /**
     * 4: el título empieza por lo escrito · 3: sus primeras palabras empiezan por cada palabra escrita ·
     * 2: las palabras escritas son prefijos de palabras seguidas del título · 1: lo contiene · 0: nada de eso.
     */
    fun score(title: String, tokens: List<String>): Int {
        if (tokens.isEmpty()) return 0
        val t = normalize(title)
        val words = t.split(' ').filter { it.isNotBlank() }
        val joined = tokens.joinToString(" ")
        return when {
            t.startsWith(joined) -> 4
            prefixRunAt(words, tokens, 0) -> 3
            words.indices.any { prefixRunAt(words, tokens, it) } -> 2
            t.contains(joined) -> 1
            else -> 0
        }
    }

    fun <T> rank(items: List<T>, tokens: List<String>, title: (T) -> String): List<T> =
        items.withIndex()
            .sortedWith(compareByDescending<IndexedValue<T>> { score(title(it.value), tokens) }.thenBy { it.index })
            .map { it.value }

    private fun prefixRunAt(words: List<String>, tokens: List<String>, start: Int): Boolean {
        if (start + tokens.size > words.size) return false
        return tokens.indices.all { i -> words[start + i].startsWith(tokens[i]) }
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9ñ ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
