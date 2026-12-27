package com.shieldstream.tv.domain

/**
 * Recuerda la pista de audio y el subtítulo elegidos a mano para cada serie/película, por perfil.
 * En subtítulos, [SUBTITLES_OFF] significa que el usuario los apagó expresamente.
 */
interface TrackMemoryRepository {
    fun audio(mediaKey: String): String?

    fun subtitle(mediaKey: String): String?

    fun saveAudio(mediaKey: String, language: String)

    fun saveSubtitle(mediaKey: String, language: String)

    fun saveSubtitlesOff(mediaKey: String)

    /** Firma de la última fuente con la que se vio la serie (ver [com.shieldstream.tv.model.SourceMemory]). */
    fun source(mediaKey: String): String? = null

    fun saveSource(mediaKey: String, signature: String) {}

    /** Subtítulo externo elegido a mano (ver [com.shieldstream.tv.model.ExternalSubtitleMemory]); null si no hay. */
    fun externalSubtitle(mediaKey: String): String? = null

    /** null lo olvida (se eligió una pista del vídeo o se apagaron los subtítulos). */
    fun saveExternalSubtitle(mediaKey: String, signature: String?) {}

    /** Ya se preguntó al terminar qué nota darle en Trakt (no se vuelve a preguntar). */
    fun ratingAsked(mediaKey: String): Boolean = false

    fun saveRatingAsked(mediaKey: String) {}

    companion object {
        const val SUBTITLES_OFF = "off"
    }
}
