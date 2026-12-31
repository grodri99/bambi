package android.provider

import android.content.ContentResolver
import java.util.concurrent.TimeUnit

object Settings {
    const val ACTION_MANAGE_UNKNOWN_APP_SOURCES = "android.settings.MANAGE_UNKNOWN_APP_SOURCES"

    object Global {
        /** Nombre del Mac (Ajustes del Sistema → General → Compartir); null si macOS no lo da. */
        private val computerName: String? by lazy {
            runCatching {
                val process = ProcessBuilder("/usr/sbin/scutil", "--get", "ComputerName").redirectErrorStream(true).start()
                if (!process.waitFor(2, TimeUnit.SECONDS)) {
                    process.destroyForcibly()
                    return@runCatching null
                }
                process.inputStream.bufferedReader().readText().trim().takeIf { process.exitValue() == 0 && it.isNotEmpty() }
            }.getOrNull()
        }

        @Suppress("UNUSED_PARAMETER")
        fun getString(resolver: ContentResolver, name: String): String? = if (name == "device_name") computerName else null
    }
}
