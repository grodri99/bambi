package com.shieldstream.tv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.Quality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class DownloadState { QUEUED, RUNNING, PAUSED, DONE, FAILED }

@Serializable
data class Download(
    val id: String = UUID.randomUUID().toString(),
    val item: SavedItem,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val source: String,
    val quality: String,
    val file: String,
    val total: Long = 0,
    val done: Long = 0,
    val state: DownloadState = DownloadState.QUEUED,
    val error: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
) {
    val key: String get() = progressKey(item.type, item.id, season, episode)
    val label: String get() = if (season != null) "${item.title} · T$season E$episode" else item.title
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/**
 * Descargas para ver sin conexión. Van de una en una, siguen donde estaban si se corta la red o se cierra Bambi y piden
 * otro enlace al debrid si el suyo caduca. La dirección lleva la clave del servicio: se guarda cifrada con las demás.
 */
class DownloadManager(
    private val config: ConfigStore,
    private val dir: File = ConfigStore.defaultFile().parentFile,
    private val secrets: SecretStore = SecretStore.default(),
    client: OkHttpClient = DesktopHttp.client,
) {
    private val http = client.newBuilder().readTimeout(40, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val file = File(dir, "downloads.json")

    var all by mutableStateOf(load())
        private set

    /** Bytes por segundo de la que se está bajando. */
    var speed by mutableStateOf(0L)
        private set

    private var job: Job? = null

    val folder: File
        get() = config.current.downloadDir.trim().takeIf { it.isNotEmpty() }?.let(::File)
            ?: File(File(System.getProperty("user.home"), "Videos").takeIf { it.isDirectory } ?: File(System.getProperty("user.home")), "Bambi")

    val pendingCount: Int get() = all.count { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING }

    fun of(item: CatalogItem, season: Int?, episode: Int?): Download? =
        all.firstOrNull { it.key == progressKey(item.type.name, item.id, season, episode) }

    /** El archivo ya descargado, si sigue en su sitio. */
    fun fileFor(item: CatalogItem, season: Int?, episode: Int?): File? =
        of(item, season, episode)?.takeIf { it.state == DownloadState.DONE }?.let { File(it.file) }?.takeIf { it.isFile }

    /** Mensaje para el usuario si no se puede. */
    fun add(item: CatalogItem, episode: Episode?, source: DesktopSource): String? {
        if (of(item, episode?.season, episode?.number)?.let { it.state != DownloadState.FAILED } == true) return "Ya está en Descargas."
        val folder = folder.apply { mkdirs() }
        if (!folder.isDirectory) return "No se puede usar la carpeta $folder. Cámbiala en Ajustes → Descargas y avisos."
        if (source.sizeBytes > 0 && folder.usableSpace < source.sizeBytes + 500_000_000L) return "No hay sitio: hacen falta ${sizeLabel(source.sizeBytes)} y quedan ${sizeLabel(folder.usableSpace)}."
        val title = if (episode != null) "${item.title} - T${episode.season}E${"%02d".format(episode.number)}" else item.title + item.year?.let { " ($it)" }.orEmpty()
        val extension = Regex("\\.(mkv|mp4|avi|ts|m2ts|webm)$", RegexOption.IGNORE_CASE).find(source.stream?.fileName ?: source.title)?.value?.lowercase() ?: ".mkv"
        val download = Download(
            item = SavedItem.of(item), season = episode?.season, episode = episode?.number, episodeTitle = episode?.title,
            source = source.title, quality = source.quality.label, file = File(folder, safeName(title) + extension).path, total = source.sizeBytes.takeIf { source.stream?.seasonPack != true } ?: 0,
        )
        secrets.set("download.${download.id}", source.url)
        write(all.filterNot { it.key == download.key } + download)
        pump()
        return null
    }

    fun pause(id: String) {
        val running = all.firstOrNull { it.id == id }?.state == DownloadState.RUNNING
        update(id) { it.copy(state = DownloadState.PAUSED) }
        if (running) { job?.cancel(); job = null; pump() }
    }

    fun resume(id: String) {
        update(id) { it.copy(state = DownloadState.QUEUED, error = null) }
        pump()
    }

    fun pauseAll() {
        write(all.map { if (it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING) it.copy(state = DownloadState.PAUSED) else it })
        job?.cancel(); job = null
    }

    fun resumeAll() {
        write(all.map { if (it.state == DownloadState.PAUSED) it.copy(state = DownloadState.QUEUED) else it })
        pump()
    }

    /** Quita la descarga y borra su archivo. */
    fun remove(id: String) {
        val d = all.firstOrNull { it.id == id } ?: return
        if (d.state == DownloadState.RUNNING) { job?.cancel(); job = null }
        write(all.filterNot { it.id == id })
        secrets.set("download.$id", null)
        scope.launch {
            // Windows no deja borrar el archivo hasta que se suelta.
            repeat(10) {
                val gone = listOf(File(d.file), File(d.file + PART)).all { f -> !f.exists() || f.delete() }
                if (gone) return@launch
                delay(400)
            }
        }
        pump()
    }

    /** Al abrir Bambi: sigue con lo que quedó a medias. */
    fun start() {
        write(all.map { if (it.state == DownloadState.RUNNING) it.copy(state = DownloadState.QUEUED) else it })
        pump()
    }

    @Synchronized
    private fun pump() {
        if (job?.isActive == true) return
        val next = all.firstOrNull { it.state == DownloadState.QUEUED } ?: return
        update(next.id) { it.copy(state = DownloadState.RUNNING, error = null) }
        job = scope.launch {
            try {
                fetch(next.id)
                update(next.id) { it.copy(state = DownloadState.DONE, done = it.total) }
                secrets.set("download.${next.id}", null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update(next.id) { it.copy(state = DownloadState.FAILED, error = e.message ?: "No se ha podido descargar") }
            } finally {
                speed = 0
            }
            job = null
            pump()
        }
    }

    private suspend fun fetch(id: String) {
        val resolver = LinkResolver()
        var failures = 0
        while (true) {
            val d = all.firstOrNull { it.id == id } ?: throw CancellationException()
            val link = secrets.get("download.$id") ?: throw IOException("Falta la dirección: vuelve a descargarla desde la ficha")
            val before = File(d.file + PART).length()
            try {
                val url = when (val check = resolver.resolve(link, config.current.debridService.title)) {
                    is LinkCheck.Ready -> check.url
                    is LinkCheck.Problem -> throw IOException(check.message)
                }
                if (download(d, url)) return
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // Un corte: si ha avanzado algo no cuenta como fallo y se sigue por donde iba.
                if (File(d.file + PART).length() > before) failures = 0
                if (++failures >= 6) throw e
                delay(3_000L * failures)
            }
        }
    }

    /** true si ha llegado al final. */
    private suspend fun download(d: Download, url: String): Boolean {
        val part = File(d.file + PART).apply { parentFile?.mkdirs() }
        val have = part.length()
        val request = Request.Builder().url(url).header("User-Agent", "Bambi").apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        http.newCall(request).execute().use { response ->
            if (response.code == 416 && have > 0) return finish(d, part, have)
            if (!response.isSuccessful) throw IOException("El servidor responde ${response.code}")
            val append = response.code == 206
            val body = response.body ?: throw IOException("Respuesta vacía")
            val total = body.contentLength().takeIf { it > 0 }?.let { it + if (append) have else 0 } ?: d.total
            if (part.parentFile.usableSpace < total - (if (append) have else 0) + 200_000_000L) throw IOException("No queda sitio en el disco")
            RandomAccessFile(part, "rw").use { out ->
                if (append) out.seek(have) else out.setLength(0)
                val buffer = ByteArray(256 * 1024)
                var done = if (append) have else 0L
                var mark = System.currentTimeMillis()
                var markBytes = done
                body.byteStream().use { input ->
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - mark >= 700) {
                            speed = (done - markBytes) * 1000 / (now - mark)
                            mark = now
                            markBytes = done
                            update(d.id, save = false) { it.copy(done = done, total = total) }
                        }
                    }
                }
                if (total > 0 && done < total) throw IOException("Se ha cortado")
                update(d.id) { it.copy(done = done, total = done) }
            }
        }
        return finish(d, part, part.length())
    }

    private fun finish(d: Download, part: File, size: Long): Boolean {
        if (size < 1_000_000) throw IOException("El enlace no era un vídeo")
        val target = File(d.file)
        java.nio.file.Files.move(part.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        update(d.id) { it.copy(done = size, total = size) }
        return true
    }

    private fun update(id: String, save: Boolean = true, change: (Download) -> Download) {
        val next = synchronized(this) { all.map { if (it.id == id) change(it) else it }.also { all = it } }
        if (save) persist(next)
    }

    private fun write(value: List<Download>) {
        synchronized(this) { all = value }
        persist(value)
    }

    private fun persist(value: List<Download>) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(ListSerializer(Download.serializer()), value))
        }
    }

    private fun load(): List<Download> = runCatching { json.decodeFromString(ListSerializer(Download.serializer()), file.readText()) }.getOrDefault(emptyList())

    companion object {
        private const val PART = ".part"

        /** Sin lo que Windows no admite en un nombre de archivo. */
        fun safeName(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trimEnd('.').take(140).ifBlank { "video" }

        /**
         * La que se propone para descargar: la mejor que ya esté lista y no pase de [maxBytes] (lo que cabe) ni de un
         * tamaño razonable; las de 80 GB solo si se eligen a mano.
         */
        fun recommend(sources: List<DesktopSource>, maxBytes: Long): DesktopSource? {
            val ready = sources.filter { it.cached && (it.sizeBytes <= 0 || it.sizeBytes < maxBytes) }
            return ready.firstOrNull { it.sizeBytes in 1..25_000_000_000L } ?: ready.firstOrNull { it.sizeBytes > 0 } ?: ready.firstOrNull()
        }
    }
}

fun sizeLabel(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0).replace('.', ',')
    else -> "${bytes / 1_048_576} MB"
}

@Composable
fun DownloadsScreen(downloads: DownloadManager, onPlay: (Download) -> Unit, onOpen: (CatalogItem) -> Unit) {
    val going = downloads.all.filter { it.state != DownloadState.DONE }
    val done = downloads.all.filter { it.state == DownloadState.DONE }.sortedByDescending { it.addedAt }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 104.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Descargas", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                    val folder = downloads.folder
                    val free = generateSequence(folder) { it.parentFile }.firstOrNull { it.isDirectory }?.usableSpace ?: 0L
                    Text("Quedan ${sizeLabel(free)} libres · $folder", color = BambiColors.Muted, fontSize = 13.sp)
                }
                if (going.any { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED }) GhostButton("Pausar todo") { downloads.pauseAll() }
                if (going.any { it.state == DownloadState.PAUSED }) GhostButton("Seguir con todo") { downloads.resumeAll() }
                GhostButton("Abrir la carpeta") { runCatching { java.awt.Desktop.getDesktop().open(downloads.folder.apply { mkdirs() }) } }
            }
        }
        if (downloads.all.isEmpty()) item(key = "empty") {
            Text("Aún no hay nada. En una ficha, «Descargar» la guarda en este PC para verla sin conexión.", color = BambiColors.Muted, fontSize = 16.sp, modifier = Modifier.padding(top = 20.dp))
        }
        items(going, key = { it.id }) { DownloadCard(it, downloads, onPlay, onOpen) }
        if (done.isNotEmpty()) item(key = "done") { Text("Listas para ver", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp)) }
        items(done, key = { it.id }) { DownloadCard(it, downloads, onPlay, onOpen) }
    }
}

@Composable
private fun DownloadCard(d: Download, downloads: DownloadManager, onPlay: (Download) -> Unit, onOpen: (CatalogItem) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(BambiShapes.Panel).background(BambiColors.Surface).border(1.dp, BambiColors.Stroke, BambiShapes.Panel).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(Modifier.width(190.dp).aspectRatio(16f / 9f).clip(BambiShapes.Poster).background(BambiColors.Placeholder)) {
            RemoteImage(BackdropUrls.card(d.item.backdropUrl, false) ?: d.item.posterUrl, Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(d.label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            d.episodeTitle?.let { Text(it, color = BambiColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            val status = when (d.state) {
                DownloadState.QUEUED -> "En cola"
                DownloadState.PAUSED -> "En pausa · ${(d.fraction * 100).toInt()} %"
                DownloadState.FAILED -> d.error ?: "Ha fallado"
                DownloadState.DONE -> if (File(d.file).isFile) sizeLabel(d.total) else "El archivo ya no está en su carpeta"
                DownloadState.RUNNING -> {
                    val left = if (downloads.speed > 0 && d.total > 0) (d.total - d.done) / downloads.speed else 0
                    listOfNotNull(
                        "${sizeLabel(d.done)} de ${sizeLabel(d.total)}",
                        downloads.speed.takeIf { it > 0 }?.let { "%.1f MB/s".format(it / 1_048_576.0).replace('.', ',') },
                        left.takeIf { it > 0 }?.let { if (it < 60) "menos de un minuto" else "faltan " + runtimeLabel((it / 60).toInt()) },
                    ).joinToString(" · ")
                }
            }
            Text(listOf(d.quality.takeIf { it != Quality.UNKNOWN.label }, status).filterNotNull().joinToString(" · "), color = if (d.state == DownloadState.FAILED) Color(0xFFFF6A72) else BambiColors.Muted, fontSize = 13.sp, maxLines = 2)
            if (d.state != DownloadState.DONE) {
                Spacer(Modifier.height(2.dp))
                ProgressBar(d.fraction, Modifier.fillMaxWidth())
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (d.state) {
                DownloadState.DONE -> GhostButton("Reproducir", primary = true) { onPlay(d) }
                DownloadState.RUNNING, DownloadState.QUEUED -> GhostButton("Pausar") { downloads.pause(d.id) }
                DownloadState.PAUSED -> GhostButton("Seguir") { downloads.resume(d.id) }
                DownloadState.FAILED -> GhostButton("Reintentar") { downloads.resume(d.id) }
            }
            GhostButton("Ficha") { onOpen(d.item.toItem()) }
            GhostButton(if (d.state == DownloadState.DONE) "Borrar" else "Cancelar") { downloads.remove(d.id) }
        }
    }
}
