package android.util

import java.io.File
import java.time.LocalDateTime

/** Registro en ~/Library/Logs/Bambi/bambi.log (5 MB y una rotación). La carpeta se puede cambiar con -Dbambi.logs. */
object Log {
    private const val MAX_BYTES = 5L * 1024 * 1024

    @Volatile
    var logFile: File = File(
        System.getProperty("bambi.logs") ?: (System.getProperty("user.home") + "/Library/Logs/Bambi"),
        "bambi.log",
    )

    private fun write(level: String, tag: String, msg: String, tr: Throwable?) {
        val line = "${LocalDateTime.now()} $level/$tag: $msg" + (tr?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: "")
        runCatching {
            synchronized(this) {
                val f = logFile
                f.parentFile?.mkdirs()
                if (f.length() > MAX_BYTES) f.renameTo(File(f.path + ".1"))
                f.appendText(line + "\n")
            }
        }
    }

    fun v(tag: String, msg: String): Int { write("V", tag, msg, null); return 0 }
    fun d(tag: String, msg: String, tr: Throwable? = null): Int { write("D", tag, msg, tr); return 0 }
    fun i(tag: String, msg: String, tr: Throwable? = null): Int { write("I", tag, msg, tr); return 0 }
    fun w(tag: String, msg: String, tr: Throwable? = null): Int { write("W", tag, msg, tr); return 0 }
    fun w(tag: String, tr: Throwable?): Int { write("W", tag, "", tr); return 0 }
    fun e(tag: String, msg: String, tr: Throwable? = null): Int { write("E", tag, msg, tr); return 0 }
}
