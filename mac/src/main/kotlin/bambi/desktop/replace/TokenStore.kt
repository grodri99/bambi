package com.shieldstream.tv.data.security

import android.util.Log
import bambi.desktop.secrets.SecretStore
import bambi.desktop.secrets.SecretsResult
import com.shieldstream.tv.domain.ApiService
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Misma API que el TokenStore de Android, sobre el llavero de macOS. */
@Singleton
class TokenStore @Inject constructor(private val store: SecretStore) {
    private val lock = Any()
    private val memory = ConcurrentHashMap<String, String>()
    private val _available = MutableStateFlow(true)

    /** false si el llavero denegó la lectura: entonces no se guarda nada para no pisar las claves. */
    val available: StateFlow<Boolean> = _available.asStateFlow()

    private val _saveFailed = MutableStateFlow(false)
    /** true si el último guardado falló: las claves nuevas solo viven hasta cerrar la app. */
    val saveFailed: StateFlow<Boolean> = _saveFailed.asStateFlow()

    init {
        when (val r = store.load()) {
            is SecretsResult.Loaded -> memory.putAll(r.values)
            SecretsResult.Denied -> {
                _available.value = false
                Log.w("TokenStore", "Llavero no disponible; no se guardarán claves")
            }
        }
    }

    fun getSecret(name: String): String? = memory[name]

    fun setSecret(name: String, value: String?) {
        synchronized(lock) {
            if (!_available.value) return
            if (value == null) memory.remove(name) else memory[name] = value
            persist()
        }
    }

    fun seedOnce(name: String, value: String) {
        val flag = "seeded_$name"
        if (!_available.value || memory[flag] == "1") return
        if (getSecret(name).isNullOrBlank() && value.isNotBlank()) memory[name] = value
        synchronized(lock) {
            memory[flag] = "1"
            persist()
        }
    }

    private fun persist() {
        val ok = store.save(memory.toMap())
        _saveFailed.value = !ok
        if (!ok) Log.w("TokenStore", "No se pudo guardar en el llavero")
    }

    /** Todos los secretos (claves de servicios, sesiones de Trakt…), para llevarlos a otro dispositivo. */
    fun exportSecrets(): Map<String, String> = synchronized(lock) { memory.toMap() }

    /** Sustituye los secretos por los de una copia de otro dispositivo (si el llavero no está disponible, nada). */
    fun importSecrets(values: Map<String, String>) {
        synchronized(lock) {
            if (!_available.value) return
            memory.clear()
            memory.putAll(values)
            persist()
        }
    }

    var token: String?
        get() = getSecret(RD_TOKEN)
        set(value) = setSecret(RD_TOKEN, value)

    val tmdbKey: String? get() = getSecret(TMDB_KEY)
    val subdlKey: String? get() = getSecret(SUBDL_KEY)
    val openSubtitlesKey: String? get() = getSecret(OPENSUBTITLES_KEY)

    companion object {
        const val RD_TOKEN = "rd_token"
        const val TMDB_KEY = "tmdb_key"
        const val SUBDL_KEY = "subdl_key"
        const val OPENSUBTITLES_KEY = "opensubtitles_key"

        fun keyNameFor(service: ApiService): String = when (service) {
            ApiService.REAL_DEBRID -> RD_TOKEN
            ApiService.TMDB -> TMDB_KEY
            ApiService.SUBDL -> SUBDL_KEY
            ApiService.OPENSUBTITLES -> OPENSUBTITLES_KEY
            ApiService.MDBLIST -> "mdblist_key"
            ApiService.AIOSTREAMS -> "aiostreams_url"
            ApiService.TORBOX -> "torbox_key"
            ApiService.PREMIUMIZE -> "premiumize_key"
            ApiService.ALLDEBRID -> "alldebrid_key"
            ApiService.DEBRID_LINK -> "debridlink_key"
            ApiService.OFFCLOUD -> "offcloud_key"
        }
    }
}
