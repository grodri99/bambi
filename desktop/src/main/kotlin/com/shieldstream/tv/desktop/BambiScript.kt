package com.shieldstream.tv.desktop

import com.shieldstream.tv.domain.SkipSegments
import java.io.File
import java.util.Locale

/**
 * Lo que el reproductor de la tele hace por encima del vídeo, para mpv: la barra con miniaturas, «Audio y subtítulos»,
 * la pausa con la sinopsis, omitir intro y resumen (IntroDB), siguiente episodio, temporizador y, al salir, qué audio y
 * subtítulos llevabas (para recordarlos en esa serie). Es un script de mpv (resources/bambi.lua), dibujado con las mismas
 * medidas y letras que la tele, que Bambi deja junto a cada reproducción.
 */
object BambiScript {
    /** Lo que se suma a los controles: pausa con sinopsis, miniaturas, pasar a otra tele, ecualizador… */
    data class Extras(
        val info: String = "",
        val pauseInfo: Boolean = false,
        val thumbs: Boolean = false,
        val nearby: Boolean = false,
        val equalizer: com.shieldstream.tv.model.EqualizerPreset = com.shieldstream.tv.model.EqualizerPreset.OFF,
        val credits: com.shieldstream.tv.model.CreditScene? = null,
        /** De qué tele viene, si se acaba de pasar aquí. */
        val from: String = "",
        val skin: com.shieldstream.tv.model.AppSkin = com.shieldstream.tv.model.AppSkin.BAMBI,
        /** Subtítulos también sobre las franjas negras. */
        val bars: Boolean = true,
    )

    /** Esquinas (imágenes, piezas, filas y ventanas), color de las ventanas y su borde (en %), del Skins.kt de la tele. */
    private fun look(skin: com.shieldstream.tv.model.AppSkin): String = when (skin) {
        com.shieldstream.tv.model.AppSkin.GLASS -> "14:14:18:28:16161D:13"
        com.shieldstream.tv.model.AppSkin.OLED -> "6:8:12:20:0A0A0A:16"
        else -> "6:8:12:20:15161E:8"
    }

    /** El filtro de sonido de mpv para cada ajuste, con las mismas curvas que la tele. */
    internal fun equalizerFilter(preset: com.shieldstream.tv.model.EqualizerPreset): String =
        listOf(60, 230, 910, 3_600, 14_000).map { hz -> hz to com.shieldstream.tv.model.EqualizerCurves.gainDb(preset, hz) }
            .filter { it.second != 0f }
            .joinToString(",") { (hz, db) -> "equalizer=f=$hz:t=o:w=1.6:g=%.0f".format(Locale.US, db) }

    /** Opciones del script para esta reproducción (--script-opts). */
    fun options(
        segments: SkipSegments?,
        nextEpisode: Boolean,
        slateCheck: Boolean = false,
        accent: String = "E50914",
        autoSubs: Boolean = false,
        subStyle: String = "",
        badges: List<String> = emptyList(),
        extras: Extras = Extras(),
    ): List<String> {
        fun range(r: com.shieldstream.tv.domain.TimeRange?) =
            r?.let { "%.1f-%.1f".format(Locale.US, it.startMs / 1000.0, if (it.endMs == Long.MAX_VALUE) -1.0 else it.endMs / 1000.0) }.orEmpty()
        return listOf(
            "bambi-intro=${range(segments?.intro)}",
            "bambi-recap=${range(segments?.recap)}",
            "bambi-outro=${range(segments?.outro)}",
            "bambi-next=${if (nextEpisode) "yes" else "no"}",
            "bambi-slate=${if (slateCheck) "yes" else "no"}",
            "bambi-accent=$accent",
            "bambi-autosubs=${if (autoSubs) "yes" else "no"}",
            "bambi-substyle=$subStyle",
            "bambi-lang=${if (com.shieldstream.tv.model.Lang.isEnglish) "en" else "es"}",
            // Las opciones de script van separadas por comas: las etiquetas, con «|».
            "bambi-badges=" + badges.joinToString("|") { it.replace(",", " ").replace("=", " ").replace("|", " ") },
            "bambi-info=${extras.info}",
            "bambi-pauseinfo=${if (extras.pauseInfo) "yes" else "no"}",
            "bambi-thumbs=${if (extras.thumbs) "yes" else "no"}",
            "bambi-nearby=${if (extras.nearby) "yes" else "no"}",
            "bambi-eq=${extras.equalizer.name}",
            "bambi-credits=${extras.credits?.name?.lowercase().orEmpty()}",
            "bambi-from=" + extras.from.replace(",", " ").replace("=", " "),
            "bambi-skin=${look(extras.skin)}",
            "bambi-bars=${if (extras.bars) "yes" else "no"}",
        )
    }

    fun write(dir: File): File = File(dir, "bambi.lua").apply {
        // Las curvas del ecualizador salen del mismo sitio que en la tele.
        val filters = com.shieldstream.tv.model.EqualizerPreset.entries.joinToString(", ") { "${it.name} = \"${equalizerFilter(it)}\"" }
        val script = checkNotNull(BambiScript::class.java.getResource("/bambi.lua")) { "falta bambi.lua" }.readText()
        writeText(script.replace("--@EQ@", "EQ = { $filters }"))
    }

    /** Las letras de la tele, para que las use mpv (Windows no las trae). */
    fun writeFonts(dir: File): File = File(dir, "fonts").apply {
        mkdirs()
        for (name in listOf("roboto_400.ttf", "roboto_500.ttf", "roboto_600.ttf", "roboto_700.ttf", "bebas_neue.ttf")) {
            BambiScript::class.java.getResourceAsStream("/$name")?.use { source -> File(this, name).outputStream().use { source.copyTo(it) } }
        }
    }

    /** Lo que el script cuenta al salir (en la salida de mpv). */
    data class Report(
        val audioLang: String?,
        val subLang: String?,
        val next: Boolean,
        val sleep: Boolean,
        val sleepAtEnd: Boolean,
        /** Era un vídeo de aviso del addon («torrent inactivo»…), no la película. */
        val slate: Boolean = false,
        val audioDelayMs: Int? = null,
        val equalizer: String? = null,
    )

    fun parse(text: String): Report {
        fun last(key: String) = Regex("$key=([^\\s]*)").findAll(text).lastOrNull()?.groupValues?.get(1)
        return Report(
            audioLang = last("bambi-alang")?.takeIf { it.isNotBlank() },
            subLang = last("bambi-slang")?.takeIf { it.isNotBlank() },
            next = "bambi-next-now" in text,
            sleep = "bambi-sleep-now" in text,
            sleepAtEnd = "bambi-sleep-episode" in text,
            slate = "bambi-slate-now" in text,
            audioDelayMs = last("bambi-adelay")?.toIntOrNull(),
            equalizer = last("bambi-eqset")?.takeIf { it.isNotBlank() },
        )
    }
}
