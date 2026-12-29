package com.shieldstream.tv.domain

/**
 * Elige la pista de castellano (España) cuando un archivo trae varias en español (#28): muchas releases duales
 * llevan latino y castellano con el mismo idioma (`spa`/`es`) y solo se distinguen por la región o la etiqueta.
 * La preferencia de idioma de ExoPlayer trata `es`, `es-419` y `es-MX` igual, así que acababa sonando el latino.
 */
object CastilianAudio {

    data class Track(val language: String?, val label: String?)

    /**
     * Índice de la pista que hay que forzar, o `null` si no hace falta (no hay español, solo hay una pista en
     * español o no hay forma de saber cuál es castellano).
     */
    fun pick(tracks: List<Track>): Int? {
        val spanish = tracks.indices.filter { isSpanish(tracks[it]) }
        if (spanish.size < 2) return null
        spanish.firstOrNull { isCastilian(tracks[it]) }?.let { return it }
        val notLatin = spanish.filterNot { isLatin(tracks[it]) }
        // Solo se elige si la distinción es clara: hay latino y queda alguna que no lo es.
        return if (notLatin.size < spanish.size) notLatin.firstOrNull() else null
    }

    fun isSpanish(track: Track): Boolean {
        val lang = track.language?.lowercase()?.replace('_', '-') ?: return labelSaysSpanish(track.label)
        return lang == "es" || lang == "spa" || lang.startsWith("es-") || lang.startsWith("spa-")
    }

    fun isLatin(track: Track): Boolean {
        val lang = track.language?.lowercase()?.replace('_', '-')
        val region = lang?.substringAfter('-', "")?.takeIf { it.isNotEmpty() }
        if (region != null && region != "es") return true
        val label = normalize(track.label)
        return LATIN_WORDS.any { label.contains(it) } || Regex("""(^|[^a-z])lat([^a-z]|$)""").containsMatchIn(label)
    }

    fun isCastilian(track: Track): Boolean {
        if (isLatin(track)) return false
        val lang = track.language?.lowercase()?.replace('_', '-')
        if (lang == "es-es" || lang == "spa-es") return true
        val label = normalize(track.label)
        return CASTILIAN_WORDS.any { label.contains(it) }
    }

    private fun labelSaysSpanish(label: String?): Boolean {
        val l = normalize(label)
        return l.contains("espanol") || l.contains("spanish") || l.contains("castellano") || l.contains("latino")
    }

    private fun normalize(text: String?): String = text.orEmpty().lowercase()
        .replace('á', 'a').replace('é', 'e').replace('í', 'i').replace('ó', 'o').replace('ú', 'u').replace('ñ', 'n')

    private val LATIN_WORDS = listOf("latin", "mexic", "hispanoam", "argentin", "neutro", "es-419", "es-mx")
    private val CASTILIAN_WORDS = listOf("castellano", "castilian", "espana", "spain", "european", "europeo", "es-es")
}
