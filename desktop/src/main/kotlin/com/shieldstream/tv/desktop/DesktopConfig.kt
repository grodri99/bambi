package com.shieldstream.tv.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shieldstream.tv.domain.DebridService
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Ajustes de la app de escritorio: claves y servicios, como en Ajustes de la Shield. */
@Serializable
data class DesktopConfig(
    val tmdbKey: String = "",
    val debrid: String = DebridService.REAL_DEBRID.name,
    val debridKey: String = "",
    val mpvPath: String = "mpv",
    val spanishFirst: Boolean = true,
    /**
     * «Solo en español» del panel de fuentes. Se guarda (antes se quitaba al cambiar de episodio o de temporada) y
     * también lo respetan «Reproducir», el siguiente episodio y las fuentes de reserva.
     */
    val spanishOnly: Boolean = false,
    /** Addons de Stremio (URL del manifest), como en Ajustes → Addons de la tele. */
    val addons: String = "",
    /** Aplicación de Trakt propia (trakt.tv/oauth/applications): Client ID y Client Secret. */
    val traktClientId: String = "",
    val traktClientSecret: String = "",
    /** Reparto y equipo en las fichas (en la tele, Ajustes → «Reparto y equipo»). */
    val showCast: Boolean = true,
    /** «No cambiar de fuente si la elegida falla» (como en la tele): al elegir una a mano, solo esa. */
    val keepChosenSource: Boolean = false,
    /**
     * Ocultar del Inicio las películas que aún no han salido en digital en España (en cines o recién estrenadas:
     * casi nunca tienen castellano todavía).
     */
    val hideUnreleased: Boolean = false,
    /** Si el audio no es español y no hay subtítulos en español, buscarlos en internet y ponerlos. */
    val autoSubtitles: Boolean = false,
    /** (Antiguo: el tamaño va ahora en [subtitleStyle].) */
    val subtitleScale: Float = 1f,
    /** Cómo se ven los subtítulos (editor del reproductor, como en la tele). */
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    /** Siguiente episodio solo en los créditos (desactivable, como en la tele). */
    val autoNext: Boolean = true,
    /** Sincronizar el vídeo con la frecuencia de la pantalla (mpv display-resample). */
    val matchRefresh: Boolean = false,
    /** Idioma del contenido (TMDB y audio preferido): ES o EN; vacío = el de Windows. */
    val language: String = "",
    /** Fuentes que no se quieren ver nunca: calidades, HDR y audio (nombres de Quality, HdrType y AudioCodec). */
    val excludedQualities: Set<String> = emptySet(),
    val excludedHdr: Set<String> = emptySet(),
    val excludedAudio: Set<String> = emptySet(),
    // --------------------------------------------------------------- lo que llegó con la 1.0.13
    /** Tema de la app: BAMBI, OLED, GLASS o CLASSIC. */
    val skin: String = com.shieldstream.tv.model.AppSkin.BAMBI.name,
    /** Difumina la imagen de los capítulos sin ver. */
    val hideSpoilers: Boolean = false,
    /** Al pausar, el logo y de qué va lo que estás viendo. */
    val pauseInfo: Boolean = true,
    /** Fotogramas al pasar por la barra de tiempo. */
    val thumbnails: Boolean = true,
    /** Segundos que se retrocede al reanudar algo a medias. */
    val resumeRewind: Int = 5,
    /** Retardo del audio (ms; positivo = suena después) y ecualizador (EqualizerPreset). */
    val audioDelayMs: Int = 0,
    val equalizer: String = com.shieldstream.tv.model.EqualizerPreset.OFF.name,
    /** Subtítulos también sobre las franjas negras. */
    val subtitlesOnBars: Boolean = true,
    /** Minutos sin tocar nada hasta el salvapantallas; 0 = desactivado. */
    val screensaverMinutes: Int = 8,
    /** Las filas del Inicio siguen cargando títulos al llegar al final. */
    val endless: Boolean = false,
    /** Preguntar la nota (Trakt) al terminar una película o una serie. */
    val askRating: Boolean = false,
    /** La serie empieza el siguiente capítulo con la misma release si está lista. */
    val sameSource: Boolean = true,
    /** Solo los addons de Stremio; y buscadores de Bambi apagados. */
    val addonsOnly: Boolean = false,
    val disabledProviders: Set<String> = emptySet(),
    /** Servicio debrid de reserva y su clave. */
    val backupDebrid: String = "",
    val backupKey: String = "",
    val mdbListKey: String = "",
    val openSubtitlesKey: String = "",
    /** Claves de los demás servicios debrid («TORBOX=…;REAL_DEBRID=…»), para no perderlas al cambiar de uno a otro. */
    val otherDebridKeys: String = "",
    /** Seguir en la tele (o recibir de ella) lo que se está viendo, y cómo se llama este PC. */
    val nearby: Boolean = true,
    val deviceName: String = "",
    /** Carpeta de las descargas; vacío = Vídeos\\Bambi. */
    val downloadDir: String = "",
    /** Reproductor externo (VLC, MPC-HC…); vacío = el de Bambi. */
    val externalPlayer: String = "",
) {
    val appSkin: com.shieldstream.tv.model.AppSkin get() = com.shieldstream.tv.model.AppSkin.fromName(skin)
    val equalizerPreset: com.shieldstream.tv.model.EqualizerPreset
        get() = com.shieldstream.tv.model.EqualizerPreset.entries.firstOrNull { it.name == equalizer } ?: com.shieldstream.tv.model.EqualizerPreset.OFF
    val backupService: DebridService? get() = DebridService.entries.firstOrNull { it.name == backupDebrid }

    /** Cambia de servicio: la clave del que se deja se guarda y, si el nuevo ya tenía la suya, vuelve. */
    fun withDebrid(service: DebridService): DesktopConfig {
        if (service == debridService) return this
        val kept = LinkedHashMap<String, String>()
        otherDebridKeys.split(';').mapNotNull { it.split('=', limit = 2).takeIf { p -> p.size == 2 } }.forEach { (name, key) -> kept[name] = key }
        if (debridKey.isNotBlank()) kept[debridService.name] = debridKey
        val spare = service == backupService
        val key = kept.remove(service.name) ?: backupKey.takeIf { spare }.orEmpty()
        return copy(
            debrid = service.name, debridKey = key, otherDebridKeys = kept.entries.joinToString(";") { "${it.key}=${it.value}" },
            // El de reserva no puede ser el mismo que el principal.
            backupDebrid = if (spare) "" else backupDebrid, backupKey = if (spare) "" else backupKey,
        )
    }

    val exclusions: com.shieldstream.tv.model.SourceExclusions
        get() = com.shieldstream.tv.model.SourceExclusions(
            qualities = com.shieldstream.tv.model.Quality.entries.filter { it.name in excludedQualities }.toSet(),
            hdrTypes = com.shieldstream.tv.model.HdrType.entries.filter { it.name in excludedHdr }.toSet(),
            audioCodecs = com.shieldstream.tv.model.AudioCodec.entries.filter { it.name in excludedAudio }.toSet(),
        )

    val debridService: DebridService get() = DebridService.entries.firstOrNull { it.name == debrid } ?: DebridService.REAL_DEBRID
}


private fun DesktopConfig.secretValues(): Map<String, String> = mapOf(
    "tmdbKey" to tmdbKey,
    "debridKey" to debridKey,
    "addons" to addons,
    "traktClientId" to traktClientId,
    "traktClientSecret" to traktClientSecret,
    "backupKey" to backupKey,
    "mdbListKey" to mdbListKey,
    "openSubtitlesKey" to openSubtitlesKey,
    "otherDebridKeys" to otherDebridKeys,
)

private fun DesktopConfig.withoutSecrets() = copy(tmdbKey = "", debridKey = "", addons = "", traktClientId = "", traktClientSecret = "", backupKey = "", mdbListKey = "", openSubtitlesKey = "", otherDebridKeys = "")

private fun DesktopConfig.withSecrets(secrets: SecretStore) = copy(
    tmdbKey = secrets.get("config.tmdbKey").orEmpty(),
    debridKey = secrets.get("config.debridKey").orEmpty(),
    addons = secrets.get("config.addons").orEmpty(),
    traktClientId = secrets.get("config.traktClientId").orEmpty(),
    traktClientSecret = secrets.get("config.traktClientSecret").orEmpty(),
    backupKey = secrets.get("config.backupKey").orEmpty(),
    mdbListKey = secrets.get("config.mdbListKey").orEmpty(),
    openSubtitlesKey = secrets.get("config.openSubtitlesKey").orEmpty(),
    otherDebridKeys = secrets.get("config.otherDebridKeys").orEmpty(),
)

/**
 * Ajustes en %APPDATA%\Bambi\config.json (en Linux, ~/.config/bambi). Las claves no van ahí: se guardan cifradas con
 * DPAPI de Windows en secrets.dat (como el Keystore de la tele), y si un config.json antiguo las tenía en claro, se
 * pasan al almacén cifrado y se borran del JSON.
 */
class ConfigStore(
    private val file: File = defaultFile(),
    private val secrets: SecretStore = SecretStore(File(file.parentFile, "secrets.dat")),
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    var current by mutableStateOf(load())
        private set

    fun save(config: DesktopConfig) {
        storeSecrets(config)
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(DesktopConfig.serializer(), config.withoutSecrets()))
        current = config
    }

    private fun storeSecrets(config: DesktopConfig) {
        config.secretValues().forEach { (name, value) ->
            val key = "config.$name"
            val wanted = value.takeIf { it.isNotBlank() }
            if (secrets.get(key) != wanted) secrets.set(key, wanted)
        }
    }

    private fun load(): DesktopConfig {
        val raw = runCatching { json.decodeFromString(DesktopConfig.serializer(), file.readText()) }.getOrNull() ?: return DesktopConfig().withSecrets(secrets)
        // Migración: claves en claro de versiones anteriores → al almacén cifrado.
        if (raw.secretValues().values.any { it.isNotBlank() }) {
            storeSecrets(raw.withSecrets(secrets).let { stored ->
                stored.copy(
                    tmdbKey = raw.tmdbKey.ifBlank { stored.tmdbKey },
                    debridKey = raw.debridKey.ifBlank { stored.debridKey },
                    addons = raw.addons.ifBlank { stored.addons },
                    traktClientId = raw.traktClientId.ifBlank { stored.traktClientId },
                    traktClientSecret = raw.traktClientSecret.ifBlank { stored.traktClientSecret },
                    backupKey = raw.backupKey.ifBlank { stored.backupKey },
                    mdbListKey = raw.mdbListKey.ifBlank { stored.mdbListKey },
                    openSubtitlesKey = raw.openSubtitlesKey.ifBlank { stored.openSubtitlesKey },
                    otherDebridKeys = raw.otherDebridKeys.ifBlank { stored.otherDebridKeys },
                )
            })
            runCatching { file.writeText(json.encodeToString(DesktopConfig.serializer(), raw.withoutSecrets())) }
        }
        return raw.withSecrets(secrets)
    }

    companion object {
        fun defaultFile(): File {
            val dir = System.getenv("APPDATA")?.let { File(it, "Bambi") }
                ?: File(System.getProperty("user.home"), ".config/bambi")
            return File(dir, "config.json")
        }
    }
}

/**
 * Estilo de los subtítulos, como el editor de la tele: tamaño y posición (en %), letra, color, fondo y borde (el
 * número de cada opción, en el orden del editor) y si los .ass mantienen su estilo original.
 */
@Serializable
data class SubtitleStyle(
    val size: Int = 100,
    val position: Int = 6,
    val font: Int = 0,
    val color: Int = 0,
    val background: Int = 0,
    val edge: Int = 0,
    val original: Boolean = true,
) {
    /** Como se lo pasa Bambi al script del reproductor: «100:6:0:0:0:0:1». */
    fun encode(): String = listOf(size, position, font, color, background, edge, if (original) 1 else 0).joinToString(":")

    companion object {
        fun decode(text: String): SubtitleStyle? {
            val v = text.split(':').map { it.trim().toIntOrNull() ?: return null }
            if (v.size < 7) return null
            return SubtitleStyle(
                size = v[0].coerceIn(50, 200),
                position = v[1].coerceIn(0, 40),
                font = v[2].coerceIn(0, 4),
                color = v[3].coerceIn(0, 4),
                background = v[4].coerceIn(0, 2),
                edge = v[5].coerceIn(0, 2),
                original = v[6] == 1,
            )
        }
    }
}
