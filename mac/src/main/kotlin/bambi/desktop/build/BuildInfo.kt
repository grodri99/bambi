package bambi.desktop.build

import java.util.Properties

/**
 * Datos de la compilación (versión, repositorio de actualizaciones y app de Trakt del proyecto) que escribe la tarea
 * generateBuildInfo de mac/build.gradle.kts en el recurso bambi-build.properties.
 */
object BuildInfo {
    val properties: Properties by lazy {
        Properties().apply { BuildInfo::class.java.getResourceAsStream("/bambi-build.properties")?.use(::load) }
    }

    val version: String get() = value("version").ifEmpty { "0.0.0" }
    val updateRepo: String get() = value("updateRepo").ifEmpty { "grodri99/bambi" }

    private fun value(key: String): String = properties.getProperty(key)?.trim().orEmpty()
}
