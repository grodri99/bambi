package com.shieldstream.tv.model

/**
 * Qué capítulo es un archivo por su nombre: «S03E05», «3x05», «T3E05», «Cap.305», «Temporada 3 Capítulo 5»… Sirve para
 * elegir el archivo dentro de un pack de temporada.
 */
object EpisodeNames {
    /** «DDP5.1», «AAC 2.0», «7.1ch»: canales de audio, que se confundían con «temporada 5, capítulo 1». */
    private val CHANNELS = Regex("(?<!\\d)[257]\\.[01](?!\\d)")

    private val ANY = Regex(
        "[st]\\d{1,2}[\\s._-]*ep?[\\s._-]*\\d{1,3}|(?<!\\d)\\d{1,2}x\\d{1,3}(?!\\d)|cap(?:[ií]tulo)?[\\s._-]*\\d{3,4}(?!\\d)",
        RegexOption.IGNORE_CASE,
    )
    private val FOLDER_SEASON = Regex("(?:season|temporada|temp|\\bs)[\\s._-]*0*(\\d{1,2})(?!\\d)", RegexOption.IGNORE_CASE)

    /** El nombre dice claramente que es ese capítulo (o que lo incluye: «S01E05E06»). */
    fun matches(name: String, season: Int, episode: Int): Boolean {
        val s = season
        val e = episode
        val two = e.toString().padStart(2, '0')
        val clear = Regex(
            "[st]0*$s[\\s._-]*(?:ep?\\d{1,3}[\\s._-]*)*ep?[\\s._-]*0*$e(?!\\d)" +
                "|(?<!\\d)0*$s\\s?x\\s?0*$e(?!\\d)" +
                "|cap(?:[ií]tulo)?[\\s._-]*0*$s$two(?!\\d)" +
                "|(?:temporada|season)\\D{0,3}0*$s(?!\\d)\\D+?(?:cap(?:[ií]tulo)?|episod(?:e|io)|ep)\\D{0,3}0*$e(?!\\d)",
            RegexOption.IGNORE_CASE,
        )
        if (clear.containsMatchIn(name)) return true
        if (ANY.containsMatchIn(name)) return false
        return Regex("(?<![\\d.])0*$s\\.0*$e(?!\\d|\\.\\d)").containsMatchIn(CHANNELS.replace(name, " "))
    }

    /** El nombre dice que es otro capítulo. */
    fun isAnother(name: String, season: Int, episode: Int): Boolean = !matches(name, season, episode) && ANY.containsMatchIn(name)

    /**
     * De [paths] (rutas dentro del pack), la posición del capítulo; null si no se puede saber. Sin nombre claro vale el
     * número suelto («Serie - 05», «05. Título»), salvo que la carpeta sea de otra temporada.
     */
    fun pick(paths: List<String>, season: Int, episode: Int): Int? {
        fun file(path: String) = path.substringAfterLast('/')
        paths.indexOfFirst { matches(file(it), season, episode) }.takeIf { it >= 0 }?.let { return it }
        val loose = Regex(
            "(?:\\bep?|episod(?:e|io)|cap(?:[ií]tulo)?|\\s-\\s)[\\s._-]*0*$episode(?!\\d)|^\\W*0*$episode(?=[\\s._-])",
            RegexOption.IGNORE_CASE,
        )
        return paths.indexOfFirst { path ->
            val folder = FOLDER_SEASON.findAll(path.substringBeforeLast('/', "")).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
            (folder == null || folder == season) && !ANY.containsMatchIn(file(path)) && loose.containsMatchIn(file(path))
        }.takeIf { it >= 0 }
    }
}
