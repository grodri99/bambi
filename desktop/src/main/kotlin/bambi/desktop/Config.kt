package bambi.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Claves y preferencias. Se guardan en un archivo del usuario, no salen del Mac. */
@Serializable
data class AppConfig(
    val tmdbKey: String = "",
    val realDebridToken: String = "",
    /** auto, vlc o iina */
    val player: String = "auto",
)

object ConfigStore {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val dir = File(System.getProperty("user.home"), "Library/Application Support/Bambi")
    private val file = File(dir, "config.json")

    fun load(): AppConfig =
        runCatching { json.decodeFromString(AppConfig.serializer(), file.readText()) }.getOrDefault(AppConfig())

    fun save(config: AppConfig) {
        dir.mkdirs()
        file.writeText(json.encodeToString(AppConfig.serializer(), config))
        // Solo lectura y escritura para el propio usuario.
        runCatching {
            file.setReadable(false, false)
            file.setReadable(true, true)
            file.setWritable(false, false)
            file.setWritable(true, true)
        }
    }
}
