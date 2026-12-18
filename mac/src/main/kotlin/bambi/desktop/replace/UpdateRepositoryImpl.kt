package com.shieldstream.tv.data.update

import android.content.Context
import android.util.Log
import com.shieldstream.tv.domain.AppUpdate
import com.shieldstream.tv.domain.AppVersion
import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.domain.UpdateState
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Actualizaciones en Mac: busca en las releases de GitHub la versión `mac-x.y.z` más nueva con su zip y avisa con el
 * diálogo de siempre. «Actualizar» abre la página de la release en el navegador: sin firma de Apple, macOS no deja
 * instalar sola una app descargada, así que se descarga y se arrastra a Aplicaciones a mano.
 */
@Singleton
class UpdateRepositoryImpl internal constructor(
    private val version: AppVersion,
    private val texts: Texts,
    private val lastCheckFile: File,
    private val fetch: () -> String,
    private val open: (String) -> Unit,
    private val scope: CoroutineScope,
) : UpdateRepository {

    @Inject constructor(
        @ApplicationContext context: Context,
        client: OkHttpClient,
        version: AppVersion,
        texts: Texts,
    ) : this(
        version, texts, File(context.dataDir, "update-check"),
        fetch = { fetchReleases(client, version) },
        open = { url -> java.awt.Desktop.getDesktop().browse(URI(url)) },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )

    private val enabled = version.name != "dev"
    private val _state = MutableStateFlow<UpdateState>(if (enabled) UpdateState.Idle else UpdateState.Unsupported)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()
    private val _promptDismissed = MutableStateFlow(false)
    override val promptDismissed: StateFlow<Boolean> = _promptDismissed.asStateFlow()
    private var job: Job? = null

    override fun check(manual: Boolean) {
        if (!enabled || job?.isActive == true) return
        val now = System.currentTimeMillis()
        val last = runCatching { lastCheckFile.readText().trim().toLong() }.getOrDefault(0L)
        if (!manual && now - last < AUTO_CHECK_INTERVAL_MS) return
        job = scope.launch {
            if (manual) _state.value = UpdateState.Checking
            runCatching { newestMac(fetch()) }
                .onSuccess { latest ->
                    runCatching { lastCheckFile.parentFile?.mkdirs(); lastCheckFile.writeText(now.toString()) }
                    _state.value = if (latest != null && isNewer(latest.version, version.name)) {
                        if (manual) _promptDismissed.value = false
                        UpdateState.Available(version.name, latest)
                    } else {
                        UpdateState.UpToDate(version.name)
                    }
                }
                .onFailure {
                    Log.w(TAG, "No se pudo comprobar: ${it.message}")
                    _state.value = if (manual) {
                        UpdateState.Failed(texts.get(StringsR.string.data_couldn_t_check_for_a_new_version), null)
                    } else {
                        UpdateState.Idle
                    }
                }
        }
    }

    override fun downloadAndInstall() {
        val update = (_state.value as? UpdateState.Available)?.update ?: (_state.value as? UpdateState.Failed)?.update ?: return
        runCatching { open(update.apkUrl) }.onFailure { Log.w(TAG, "No se pudo abrir el navegador: ${it.message}") }
        _promptDismissed.value = true
    }

    override fun dismissPrompt() {
        _promptDismissed.value = true
    }

    companion object {
        private const val TAG = "UpdateRepository"
        private const val AUTO_CHECK_INTERVAL_MS = 6 * 3_600_000L
        const val TAG_PREFIX = "mac-"

        private fun fetchReleases(client: OkHttpClient, version: AppVersion): String {
            val request = Request.Builder()
                .url("https://api.github.com/repos/${version.updateRepo}/releases?per_page=30")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Bambi-Mac/${version.name}")
                .build()
            return client.newCall(request).execute().use { r ->
                check(r.isSuccessful) { "GitHub HTTP ${r.code}" }
                r.body?.string().orEmpty()
            }
        }

        /**
         * De la lista de releases, la de Mac más nueva que ya tenga su zip. «La última» de GitHub no vale: suele ser la
         * de la tele. `apkUrl` lleva la página de la release (es lo que se abre).
         */
        fun newestMac(body: String): AppUpdate? =
            (Json.parseToJsonElement(body) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .filter { it.str("draft") != "true" && it.str("tag_name")?.startsWith(TAG_PREFIX) == true }
                .mapNotNull { r ->
                    val zip = (r["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                        .firstOrNull { a -> a.str("name")?.let { it.endsWith(".zip", true) && it.contains("mac", true) } == true }
                        ?: return@mapNotNull null
                    AppUpdate(
                        version = r.str("tag_name")!!.removePrefix(TAG_PREFIX),
                        notes = r.str("body").orEmpty(),
                        apkUrl = r.str("html_url") ?: zip.str("browser_download_url") ?: return@mapNotNull null,
                        sizeBytes = zip["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                    )
                }
                .maxWithOrNull { a, b -> if (isNewer(a.version, b.version)) 1 else if (isNewer(b.version, a.version)) -1 else 0 }

        /** "1.0.10" > "1.0.9"; ignora sufijos ("-beta"). */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }

        private fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    }
}
