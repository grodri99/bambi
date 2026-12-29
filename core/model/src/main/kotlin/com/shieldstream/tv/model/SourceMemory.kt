package com.shieldstream.tv.model

/**
 * Recuerda con qué fuente se vio una serie (grupo de la release, calidad y buscador) para empezar el siguiente
 * capítulo con la misma: así no cambian el idioma, el audio ni los subtítulos de un capítulo a otro.
 */
object SourceMemory {
    private val GROUP = Regex("-([A-Za-z0-9]{2,16})(?:\\.(?:mkv|mp4|avi|m2ts|ts|webm|srt|ass|ssa|sub|vtt|zip))?$", RegexOption.IGNORE_CASE)

    /** Lo que va tras el último guion y no es el grupo («WEB-DL», «x264-HEVC»…). */
    private val NOT_GROUPS = setOf(
        "dl", "rip", "hd", "sd", "x264", "x265", "h264", "h265", "hevc", "avc", "av1", "480p", "720p", "1080p",
        "2160p", "4k", "hdr", "dv", "atmos", "ac3", "aac", "dts", "dd", "ddp", "esp", "spa", "cast", "lat", "multi",
    )

    fun releaseGroup(name: String): String? {
        val firstLine = name.lineSequence().firstOrNull()?.trim().orEmpty()
        val group = GROUP.find(firstLine)?.groupValues?.get(1)?.lowercase() ?: return null
        return group.takeUnless { it in NOT_GROUPS }
    }

    fun signature(source: StreamSource): String = listOf(
        releaseGroup(source.fileName ?: source.title).orEmpty(),
        source.quality.name,
        source.provider,
    ).joinToString(SEPARATOR)

    /** 0 si no se parece; el grupo de la release pesa más que la calidad o el buscador. */
    fun score(source: StreamSource, signature: String): Int {
        // Con límite: hay addons con el separador en el nombre («AIOStreams | ElfHosted») y nunca se recordaban.
        val parts = signature.split(SEPARATOR, limit = 3)
        if (parts.size != 3) return 0
        val (group, quality, provider) = parts
        val mine = signature(source).split(SEPARATOR, limit = 3)
        var score = 0
        if (group.isNotBlank() && mine[0] == group) score += 2
        if (mine[1] == quality) score += 1
        if (provider.isNotBlank() && mine[2] == provider) score += 1
        return score
    }

    /**
     * Sube al principio la fuente más parecida a la recordada, solo si comparte grupo de release y se puede empezar
     * ya ([usable]: en caché o enlace directo). Si no, el orden queda igual.
     */
    fun prefer(sorted: List<StreamSource>, signature: String?, usable: (StreamSource) -> Boolean): List<StreamSource> {
        if (signature.isNullOrBlank() || sorted.size < 2) return sorted
        val best = sorted.withIndex()
            .filter { usable(it.value) }
            .maxByOrNull { score(it.value, signature) * 1000 - it.index }
            ?: return sorted
        if (best.index == 0 || score(best.value, signature) < MIN_SCORE) return sorted
        return listOf(best.value) + sorted.filterIndexed { index, _ -> index != best.index }
    }

    private const val SEPARATOR = "|"
    private const val MIN_SCORE = 3
}

/**
 * Subtítulo externo elegido a mano en una serie: idioma, proveedor y grupo de la release. En el capítulo siguiente se
 * busca y se pone el que más se le parezca.
 */
object ExternalSubtitleMemory {
    private const val SEPARATOR = "|"

    fun signature(item: ExternalSubtitle): String = listOf(
        item.language,
        item.provider,
        SourceMemory.releaseGroup(item.release.removePrefix("(Latino) ")).orEmpty(),
    ).joinToString(SEPARATOR)

    fun language(signature: String): String? = signature.split(SEPARATOR).firstOrNull()?.ifBlank { null }

    /** 0 = nada en común; el grupo de la release pesa más que el proveedor. */
    fun score(item: ExternalSubtitle, signature: String): Int {
        val parts = signature.split(SEPARATOR)
        if (parts.size != 3) return 0
        val (_, provider, group) = parts
        val itemGroup = SourceMemory.releaseGroup(item.release.removePrefix("(Latino) ")).orEmpty()
        var score = 0
        if (group.isNotBlank() && itemGroup == group) score += 2
        if (item.provider == provider) score += 1
        return score
    }
}
