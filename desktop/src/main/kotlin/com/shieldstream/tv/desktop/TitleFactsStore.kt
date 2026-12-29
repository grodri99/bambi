package com.shieldstream.tv.desktop

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.TitleFacts
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Logo, edad, duración y sinopsis de cada carátula. Se guardan en disco (30 días): al volver a abrir Bambi salen al
 * momento y no se vuelven a pedir a TMDB.
 */
object TitleFactsStore {
    @Serializable
    private data class Saved(
        val at: Long,
        val age: String? = null,
        val duration: String? = null,
        val genres: List<String> = emptyList(),
        val logo: String? = null,
        val overview: String? = null,
    )

    private const val KEEP_MS = 30L * 24 * 3600 * 1000
    private const val MAX = 3000
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), Saved.serializer())
    private val file: File get() = File(ConfigStore.defaultFile().parentFile, "title-facts.json")
    private val saved: ConcurrentHashMap<String, Saved> by lazy {
        val now = System.currentTimeMillis()
        val read = runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyMap())
        ConcurrentHashMap(read.filterValues { now - it.at < KEEP_MS })
    }
    private val gate = Semaphore(6)
    @Volatile private var dirtySince = 0L

    private fun key(item: CatalogItem) = item.key + ":" + Lang.current.code

    fun peek(item: CatalogItem): TitleFacts? = saved[key(item)]?.let { TitleFacts(it.age, it.duration, it.genres, it.logo, it.overview) }

    suspend fun get(item: CatalogItem, fetch: suspend () -> TitleFacts): TitleFacts {
        peek(item)?.let { return it }
        return gate.withPermit {
            peek(item) ?: fetch().also { f ->
                saved[key(item)] = Saved(System.currentTimeMillis(), f.ageRating, f.duration, f.genres, f.logoUrl, f.overview)
                saveSoon()
            }
        }
    }

    /** Se escribe como mucho cada 5 segundos: al abrir el Inicio llegan decenas seguidas. */
    private fun saveSoon() {
        synchronized(this) {
            if (dirtySince != 0L) return
            dirtySince = System.currentTimeMillis()
        }
        kotlin.concurrent.thread(isDaemon = true, name = "bambi-facts") {
            Thread.sleep(5_000)
            synchronized(this) { dirtySince = 0L }
            runCatching {
                val keep = if (saved.size <= MAX) saved.toMap() else saved.entries.sortedByDescending { it.value.at }.take(MAX).associate { it.key to it.value }
                file.parentFile?.mkdirs()
                val tmp = File(file.path + ".tmp")
                tmp.writeText(json.encodeToString(serializer, keep))
                java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }

    fun clear() {
        saved.clear()
        runCatching { file.delete() }
    }
}
