package bambi.desktop

import java.io.File

/** Reinicio de la app: lo engancha Main; las pantallas originales solo llaman a restart(). */
object AppLifecycle {
    @Volatile var onRestart: (() -> Unit)? = null

    fun restart() {
        onRestart?.invoke()
    }

    /** Carpeta del .app si se está ejecutando empaquetado (…/Bambi.app/Contents/…); null con `gradle run`. */
    fun bundlePath(): File? {
        var f: File? = System.getProperty("compose.application.resources.dir")?.let(::File)
            ?: File(System.getProperty("java.home"))
        while (f != null) {
            if (f.name.endsWith(".app")) return f
            f = f.parentFile
        }
        return null
    }

    /** Relanza el .app y sale; devuelve false si no se está en un paquete. */
    fun relaunchBundle(): Boolean {
        val app = bundlePath() ?: return false
        return runCatching {
            ProcessBuilder("/usr/bin/open", "-n", app.path).start()
            true
        }.getOrDefault(false)
    }
}
