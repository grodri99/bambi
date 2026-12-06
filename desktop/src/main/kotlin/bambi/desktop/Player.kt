package bambi.desktop

import java.io.File

/** Reproduce el vídeo abriendo el enlace en VLC o IINA, que son gratuitos y manejan bien cualquier formato. */
object ExternalPlayer {

    private fun installed(app: String): Boolean =
        File("/Applications/$app.app").exists() ||
            File(System.getProperty("user.home"), "Applications/$app.app").exists()

    /** Devuelve el nombre del reproductor usado, o un error si no hay ninguno instalado. */
    fun open(url: String, preference: String): Result<String> {
        val app = when (preference) {
            "vlc" -> "VLC".takeIf { installed(it) }
            "iina" -> "IINA".takeIf { installed(it) }
            else -> listOf("IINA", "VLC").firstOrNull { installed(it) }
        } ?: return Result.failure(
            IllegalStateException("No encuentro VLC ni IINA. Instala uno (por ejemplo VLC desde videolan.org) y vuelve a probar."),
        )
        return runCatching {
            ProcessBuilder("open", "-a", app, url).redirectErrorStream(true).start()
            app
        }
    }
}
