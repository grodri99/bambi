package com.shieldstream.tv.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Profile
import com.shieldstream.tv.model.ProfilePin
import com.shieldstream.tv.model.ProfileTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Un título guardado (Mi lista, «Seguir viendo»): lo justo para pintar su póster y abrir su ficha. */
@Serializable
data class SavedItem(
    val id: String,
    val imdbId: String? = null,
    val type: String,
    val title: String,
    val overview: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Float? = null,
    /** Cuándo entró en Mi lista (para ordenarla igual que Trakt). */
    val addedAt: Long = 0,
) {
    fun toItem() = CatalogItem(id, imdbId, MediaType.valueOf(type), title, overview, posterUrl, backdropUrl, year, rating)

    companion object {
        fun of(item: CatalogItem) = SavedItem(
            item.id, item.imdbId, item.type.name, item.title, item.overview, item.posterUrl, item.backdropUrl, item.year, item.rating,
        )
    }
}

/** Por dónde vas en una película o episodio, en segundos. */
@Serializable
data class SavedProgress(
    val item: SavedItem,
    val season: Int? = null,
    val episode: Int? = null,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val updatedAt: Long = 0,
    val finished: Boolean = false,
) {
    val key: String get() = progressKey(item.type, item.id, season, episode)
    val fraction: Float get() = if (durationSec > 0) (positionSec / durationSec).toFloat().coerceIn(0f, 1f) else 0f

    /** Como en la tele: se reanuda desde los 30 s y hasta el 93 %. */
    val resumable: Boolean get() = !finished && positionSec >= 30 && (durationSec <= 0 || fraction < 0.93f)
}

fun progressKey(type: String, id: String, season: Int?, episode: Int?) =
    if (season != null && episode != null) "$type:$id:$season:$episode" else "$type:$id"

@Serializable
data class DesktopProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val avatar: Int = 0,
    val image: String? = null,
    /** PIN de 4 cifras, guardado como hash (el mismo cálculo que en la tele: [ProfilePin]). */
    val pinHash: String? = null,
    /** Perfil infantil: Inicio, portada y búsqueda solo con títulos para niños. */
    val kids: Boolean = false,
    /** Edad máxima del catálogo de un perfil infantil. */
    val kidsMaxAge: Int = com.shieldstream.tv.model.KidsAge.DEFAULT,
    /** Acento del perfil (Bambi, Océano, Bosque, Oro, Violeta, Rosa): focos, progreso y reproductor. */
    val theme: String = ProfileTheme.BAMBI.name,
    /** Usuario de Trakt conectado en este perfil (la sesión va cifrada aparte). */
    val traktUser: String? = null,
    /** Categorías del Inicio ocultas en este perfil (como en la tele; por defecto, las mismas). */
    val hiddenCategories: Set<String> = com.shieldstream.tv.model.Category.DEFAULT_HIDDEN,
    /** Qué sale en el Inicio de este perfil, en qué orden, y qué va en la portada. */
    val homeLayout: HomeLayout = HomeLayout(),
) {
    val initial: String get() = name.trim().take(1).uppercase().ifBlank { "?" }
    val locked: Boolean get() = pinHash != null
    val profileTheme: ProfileTheme get() = ProfileTheme.entries.firstOrNull { it.name == theme } ?: ProfileTheme.BAMBI

    fun withPin(pin: String?): DesktopProfile = copy(pinHash = pin?.let { ProfilePin.hash(id, it) })

    fun pinMatches(pin: String): Boolean = pinHash == null || pinHash == ProfilePin.hash(id, pin)

    companion object {
        /** Como en la tele: hasta 5 perfiles. */
        const val MAX = Profile.MAX

        fun isValidPin(pin: String) = pin.length == ProfilePin.LENGTH && pin.all { it.isDigit() }
    }
}

@Serializable
data class LibraryFile(
    val myList: List<SavedItem> = emptyList(),
    val progress: List<SavedProgress> = emptyList(),
    /** Audio y subtítulos elegidos por serie (clave: "TV:id"), como «memoria de pistas» en la tele. */
    val tracks: Map<String, TrackPreference> = emptyMap(),
    /** Con qué fuente se vio cada serie (release, calidad y buscador), para seguir con la misma. */
    val releases: Map<String, String> = emptyMap(),
    val recentSearches: List<String> = emptyList(),
    /** Listas propias del perfil («Para ver en familia», «Pendientes de terror»…) y listas de Trakt añadidas. */
    val lists: List<CustomList> = emptyList(),
    /** Episodios: capítulos nuevos descartados («id:temporada:capítulo») y series quitadas de ahí. */
    val dismissedEpisodes: Set<String> = emptySet(),
    val hiddenShows: Set<String> = emptySet(),
)

/**
 * Una lista más, aparte de Mi lista. Las propias se llenan desde las fichas («Añadir a una lista»). Las de Trakt
 * ([traktPath], p. ej. «/users/juan/lists/terror») son de otra persona: se leen de Trakt y se guardan aquí para
 * enseñarlas al momento; no se pueden editar desde Bambi.
 */
@Serializable
data class CustomList(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val items: List<SavedItem> = emptyList(),
    val traktPath: String? = null,
    /** Dueño de la lista de Trakt (para enseñarlo: «de juan»). */
    val traktUser: String? = null,
    val updatedAt: Long = 0,
) {
    val isTrakt: Boolean get() = traktPath != null
    fun contains(item: CatalogItem) = items.any { it.id == item.id && it.type == item.type.name }
}

@Serializable
data class TrackPreference(val audioLang: String? = null, val subLang: String? = null)

private val libraryJson = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

/**
 * Perfiles de escritorio (como en la tele: cada uno con su icono, su lista y su progreso). Siempre hay al menos uno:
 * la primera vez, o al venir de una versión sin perfiles (library.json), se crea «Principal» con lo que hubiera.
 */
class ProfileStore(private val dir: File = ConfigStore.defaultFile().parentFile) {
    private val file = File(dir, "profiles.json")
    var profiles by mutableStateOf(load())
        private set

    /** Lo mismo que [profiles], para quien lo sigue fuera de la interfaz (Trakt). */
    val flow = MutableStateFlow(profiles)

    private val libraries = HashMap<String, LibraryStore>()

    init {
        if (profiles.isEmpty()) migrate()
    }

    val canAdd: Boolean get() = profiles.size < DesktopProfile.MAX

    /** Guarda un perfil nuevo o editado. Uno nuevo cuando ya hay [DesktopProfile.MAX] no se añade (false). */
    fun save(profile: DesktopProfile): Boolean {
        val list = profiles.toMutableList()
        val index = list.indexOfFirst { it.id == profile.id }
        when {
            index >= 0 -> list[index] = profile
            list.size >= DesktopProfile.MAX -> return false
            else -> list += profile
        }
        write(list)
        return true
    }

    /** Borra un perfil con su lista y su progreso. El último no se puede borrar (false). */
    fun delete(id: String): Boolean {
        if (profiles.none { it.id == id } || profiles.size <= 1) return false
        write(profiles.filterNot { it.id == id })
        synchronized(libraries) { libraries.remove(id) }
        File(dir, "library-$id.json").delete()
        return true
    }

    fun byId(id: String): DesktopProfile? = profiles.firstOrNull { it.id == id }

    private fun migrate() {
        val main = DesktopProfile(id = Profile.DEFAULT_ID, name = "Principal")
        val legacy = File(dir, "library.json")
        val target = File(dir, "library-${main.id}.json")
        if (legacy.isFile && !target.exists()) {
            dir.mkdirs()
            legacy.copyTo(target)
            legacy.renameTo(File(dir, "library.json.migrado"))
        }
        write(listOf(main))
    }

    private fun write(list: List<DesktopProfile>) {
        dir.mkdirs()
        file.writeText(libraryJson.encodeToString(ListSerializer(DesktopProfile.serializer()), list))
        profiles = list
        flow.value = list
    }

    private fun load(): List<DesktopProfile> = runCatching {
        libraryJson.decodeFromString(ListSerializer(DesktopProfile.serializer()), file.readText())
    }.getOrDefault(emptyList())

    /** Biblioteca del perfil: siempre la misma instancia, para que la interfaz y Trakt vean los mismos cambios. */
    fun library(profile: DesktopProfile): LibraryStore = library(profile.id)

    fun library(profileId: String): LibraryStore = synchronized(libraries) {
        libraries.getOrPut(profileId) { LibraryStore(File(dir, "library-$profileId.json")) }
    }
}

/** Mi lista y el progreso de un perfil, guardados en library-<perfil>.json. */
class LibraryStore(private val file: File) {
    private var data by mutableStateOf(load())

    /** Lo mismo que [myList]/[progress], para quien lo sigue fuera de la interfaz (Trakt). */
    val state = MutableStateFlow(data)

    /** Cambios en Mi lista hechos por el usuario (no los que llegan de Trakt), para subirlos a Trakt. */
    val myListChanges = MutableSharedFlow<Pair<SavedItem, Boolean>>(extraBufferCapacity = 64)

    /** Claves quitadas a mano de «Seguir viendo», para quitarlas también de Trakt. */
    val cleared = MutableSharedFlow<String>(extraBufferCapacity = 64)

    val myList: List<SavedItem> get() = data.myList
    val progress: List<SavedProgress> get() = data.progress

    fun inMyList(item: CatalogItem) = data.myList.any { it.id == item.id && it.type == item.type.name }

    fun toggleMyList(item: CatalogItem) {
        val added = !inMyList(item)
        val saved = SavedItem.of(item).copy(addedAt = System.currentTimeMillis())
        val list = if (!added) data.myList.filterNot { it.id == item.id && it.type == item.type.name } else listOf(saved) + data.myList
        // Al volver a añadirla a Mi lista, la serie vuelve también a Episodios.
        write(data.copy(myList = list, hiddenShows = if (added) data.hiddenShows - item.id else data.hiddenShows))
        myListChanges.tryEmit(saved to added)
    }

    // --------------------------------------------------------------- Episodios

    val dismissedEpisodes: Set<String> get() = data.dismissedEpisodes
    val hiddenShows: Set<String> get() = data.hiddenShows

    fun dismissEpisodes(keys: Collection<String>) = write(data.copy(dismissedEpisodes = (data.dismissedEpisodes + keys).toList().takeLast(3000).toSet()))

    fun hideShow(id: String) = write(data.copy(hiddenShows = data.hiddenShows + id))

    // --------------------------------------------------------------- otras listas

    val lists: List<CustomList> get() = data.lists

    fun list(id: String): CustomList? = data.lists.firstOrNull { it.id == id }

    fun createList(name: String, first: CatalogItem? = null): CustomList {
        val list = CustomList(
            name = name.trim().ifBlank { "Lista nueva" },
            items = listOfNotNull(first?.let { SavedItem.of(it).copy(addedAt = System.currentTimeMillis()) }),
            updatedAt = System.currentTimeMillis(),
        )
        write(data.copy(lists = data.lists + list))
        return list
    }

    fun renameList(id: String, name: String) = updateList(id) { it.copy(name = name.trim().ifBlank { it.name }) }

    fun deleteList(id: String) = write(data.copy(lists = data.lists.filterNot { it.id == id }))

    /** Pone o quita un título de una lista propia (las de Trakt no se tocan). */
    fun toggleInList(id: String, item: CatalogItem) = updateList(id) { list ->
        if (list.isTrakt) return@updateList list
        val items = if (list.contains(item)) list.items.filterNot { it.id == item.id && it.type == item.type.name }
        else listOf(SavedItem.of(item).copy(addedAt = System.currentTimeMillis())) + list.items
        list.copy(items = items, updatedAt = System.currentTimeMillis())
    }

    /** Añade (o pone al día, si ya estaba) una lista de Trakt con lo que tiene ahora. */
    fun saveTraktList(path: String, name: String, user: String?, items: List<CatalogItem>): CustomList {
        val saved = items.map { SavedItem.of(it) }
        val existing = data.lists.firstOrNull { it.traktPath == path }
        val list = (existing ?: CustomList(name = name, traktPath = path, traktUser = user))
            .copy(name = name.ifBlank { existing?.name ?: "Lista de Trakt" }, items = saved, updatedAt = System.currentTimeMillis())
        write(data.copy(lists = if (existing != null) data.lists.map { if (it.id == existing.id) list else it } else data.lists + list))
        return list
    }

    private fun updateList(id: String, change: (CustomList) -> CustomList) {
        if (data.lists.none { it.id == id }) return
        write(data.copy(lists = data.lists.map { if (it.id == id) change(it) else it }))
    }

    fun progressFor(item: CatalogItem, season: Int? = null, episode: Int? = null): SavedProgress? =
        data.progress.firstOrNull { it.key == progressKey(item.type.name, item.id, season, episode) }

    /** Lo último de cada título que no has terminado, lo más reciente primero. */
    fun continueWatching(): List<SavedProgress> = data.progress
        .filter { it.resumable }
        .sortedByDescending { it.updatedAt }
        .distinctBy { it.item.type + it.item.id }

    fun record(entry: SavedProgress) {
        val rest = data.progress.filterNot { it.key == entry.key }
        write(data.copy(progress = (listOf(entry) + rest).take(MAX_PROGRESS)))
    }

    /** Quitar de «Seguir viendo» (a mano): se olvida el progreso de esa película o episodio. */
    fun clear(key: String) {
        if (data.progress.none { it.key == key }) return
        write(data.copy(progress = data.progress.filterNot { it.key == key }))
        cleared.tryEmit(key)
    }

    fun tracksFor(item: CatalogItem): TrackPreference? = data.tracks["${item.type.name}:${item.id}"]

    fun saveTracks(item: CatalogItem, preference: TrackPreference) {
        if (preference.audioLang == null && preference.subLang == null) return
        write(data.copy(tracks = data.tracks + ("${item.type.name}:${item.id}" to preference)))
    }

    fun releaseFor(item: CatalogItem): String? = data.releases["${item.type.name}:${item.id}"]

    fun saveRelease(item: CatalogItem, signature: String) {
        if (releaseFor(item) == signature) return
        write(data.copy(releases = data.releases + ("${item.type.name}:${item.id}" to signature)))
    }

    val recentSearches: List<String> get() = data.recentSearches

    fun rememberSearch(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        write(data.copy(recentSearches = (listOf(q) + data.recentSearches.filterNot { it.equals(q, true) }).take(8)))
    }

    fun forgetSearches() = write(data.copy(recentSearches = emptyList()))

    // --------------------------------------------------------------- lo que llega de Trakt (sin volver a subirlo)

    /** Progreso de fuera: entra si es más reciente que el de aquí. */
    fun importProgress(entries: Collection<SavedProgress>) {
        if (entries.isEmpty()) return
        val byKey = data.progress.associateBy { it.key }.toMutableMap()
        for (entry in entries) {
            val mine = byKey[entry.key]
            if (mine != null && mine.updatedAt >= entry.updatedAt) continue
            // Si ya lo teníamos con su ficha (póster, título), se conserva.
            byKey[entry.key] = if (mine != null && entry.item.title.isBlank()) entry.copy(item = mine.item) else entry
        }
        write(data.copy(progress = byKey.values.sortedByDescending { it.updatedAt }.take(MAX_PROGRESS)))
    }

    fun removeProgress(keys: Collection<String>) {
        if (keys.isEmpty()) return
        val set = keys.toSet()
        write(data.copy(progress = data.progress.filterNot { it.key in set }))
    }

    fun importMyList(added: Collection<SavedItem>, removed: Collection<Pair<String, String>>) {
        if (added.isEmpty() && removed.isEmpty()) return
        val gone = removed.toSet()
        val kept = data.myList.filterNot { (it.type to it.id) in gone }
        val fresh = added.filter { a -> kept.none { it.type == a.type && it.id == a.id } }
        write(data.copy(myList = (fresh + kept).sortedByDescending { it.addedAt }))
    }

    /** Completa la ficha (título, póster) de lo que llegó de Trakt solo con su id. */
    fun updateItem(item: SavedItem) {
        fun SavedItem.same() = type == item.type && id == item.id
        write(
            data.copy(
                myList = data.myList.map { if (it.same()) item.copy(addedAt = it.addedAt) else it },
                progress = data.progress.map { if (it.item.same()) it.copy(item = item) else it },
            ),
        )
    }

    /** Títulos guardados sin ficha (llegados de Trakt), para buscar su póster y su nombre. */
    fun itemsWithoutDetails(): List<SavedItem> =
        (data.myList + data.progress.map { it.item }).filter { it.title.isBlank() }.distinctBy { it.type + it.id }

    @Synchronized
    private fun write(value: LibraryFile) {
        file.parentFile?.mkdirs()
        file.writeText(libraryJson.encodeToString(LibraryFile.serializer(), value))
        data = value
        state.value = value
    }

    private fun load(): LibraryFile = runCatching {
        libraryJson.decodeFromString(LibraryFile.serializer(), file.readText())
    }.getOrDefault(LibraryFile())

    private companion object {
        const val MAX_PROGRESS = 2000
    }
}
