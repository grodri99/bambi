package com.shieldstream.tv.desktop

import java.io.File

/** Abrir el vídeo en otro reproductor (VLC, MPC-HC, PotPlayer…). Lo que se vea ahí no llega a Bambi: no guarda el punto. */
object ExternalPlayer {
    private val folders get() = listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"))

    /** Los que se encuentran instalados: nombre y ruta. */
    fun installed(): List<Pair<String, String>> = listOf(
        "VLC" to "VideoLAN\\VLC\\vlc.exe",
        "MPC-HC" to "MPC-HC\\mpc-hc64.exe",
        "MPC-HC (K-Lite)" to "K-Lite Codec Pack\\MPC-HC64\\mpc-hc64.exe",
        "PotPlayer" to "DAUM\\PotPlayer\\PotPlayerMini64.exe",
    ).mapNotNull { (name, path) -> folders.map { File(it, path) }.firstOrNull { it.isFile }?.let { name to it.path } }

    fun open(path: String, request: PlayRequest): String {
        val name = File(path).nameWithoutExtension
        val start = request.startSec.toInt()
        val at = when {
            start <= 0 -> emptyList()
            "vlc" in name.lowercase() -> listOf("--start-time=$start")
            "mpc" in name.lowercase() -> listOf("/startpos", formatClock(request.startSec).let { if (it.count { c -> c == ':' } == 1) "00:$it" else it })
            else -> emptyList()
        }
        return runCatching {
            ProcessBuilder(listOf(path, request.source.url) + at).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            "Abierto en $name"
        }.getOrElse { "No se ha podido abrir $name. Revisa la ruta en Ajustes → Reproducción." }
    }
}
