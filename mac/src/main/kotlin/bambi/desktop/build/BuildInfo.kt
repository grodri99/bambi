package bambi.desktop.build

import java.util.Properties

/**
 * Lo que fija la compilación (`bambi-build.properties`, generado por Gradle): versión, repositorio de las
 * actualizaciones y, en las versiones publicadas, la app de Trakt del proyecto (como el APK de la tele).
 */
object BuildInfo {
    val properties: Properties by lazy {
        Properties().apply { BuildInfo::class.java.getResourceAsStream("/bambi-build.properties")?.use(::load) }
    }
    val version: String get() = System.getProperty("bambi.version") ?: properties.getProperty("version")?.trim().orEmpty().ifEmpty { "dev" }
    val updateRepo: String get() = properties.getProperty("updateRepo")?.trim().orEmpty().ifEmpty { "grodri99/bambi" }
}
