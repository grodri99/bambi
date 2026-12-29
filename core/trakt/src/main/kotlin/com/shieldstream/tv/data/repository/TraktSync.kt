package com.shieldstream.tv.data.repository

import com.shieldstream.tv.domain.MyListChange
import com.shieldstream.tv.domain.MyListEntry
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.domain.ScrobbleAction
import com.shieldstream.tv.domain.TraktAuthPoll
import com.shieldstream.tv.domain.TraktCredentials
import com.shieldstream.tv.domain.TraktDeviceCode
import com.shieldstream.tv.domain.TraktRatingTarget
import com.shieldstream.tv.domain.TraktRepository
import kotlinx.serialization.json.add
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import com.shieldstream.tv.domain.TraktPersonalList
import com.shieldstream.tv.domain.TraktListsRepository
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.model.WatchProgress
import com.shieldstream.tv.model.YearPlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * Sincronización con Trakt por perfil (código de dispositivo, scrobble, «Seguir viendo», vistos, Mi lista =
 * watchlist, puntuaciones y recomendaciones). Es la misma lógica en la tele y en escritorio: lo que depende de cada
 * plataforma (tokens, preferencias de sincronización, textos, registro) llega por [platform].
 */
class TraktSync(
    private val client: TraktClient,
    private val credentials: TraktCredentials,
    private val profiles: ProfileRepository,
    private val progress: WatchProgressRepository,
    private val myList: MyListRepository,
    private val json: Json,
    private val platform: TraktPlatform,
) : TraktRepository, TraktListsRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val tokenLocks = ConcurrentHashMap<String, Mutex>()
    private val scrobbleLocks = ConcurrentHashMap<String, Mutex>()
    private val syncPrefs = platform.syncPrefs

    private val playbackIds = ConcurrentHashMap<String, Long>()
    @Volatile private var lastSyncAttempt = 0L

    private val _lists = MutableStateFlow(readLists(profiles.active.value.id))
    override val lists: StateFlow<List<TraktPersonalList>> = _lists.asStateFlow()

    override val isConfigured: Boolean get() = credentials.isConfigured

    /** Para la sincronización y sus tareas (escritorio la rehace si cambian las credenciales). */
    fun close() {
        scope.cancel()
    }
    override val isConnected: Boolean get() = session(profiles.active.value.id) != null

    init {
        scope.launch {
            profiles.active.distinctUntilChangedBy { it.id }.drop(1).collect {
                playbackIds.clear()
                _lists.value = readLists(it.id)
                syncActive(force = true)
            }
        }
        scope.launch {
            progress.cleared.collect { change -> removePlayback(change.profileId, change.key) }
        }
        scope.launch {
            myList.changes.collect { pushWatchlist(it) }
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putSecret() {
        if (credentials.clientSecret.isNotBlank()) put("client_secret", credentials.clientSecret)
    }

    override suspend fun requestDeviceCode(): Result<TraktDeviceCode> = runCatching {
        check(isConfigured) { platform.text(TraktText.NOT_CONFIGURED) }
        val response = client.post("/oauth/device/code", buildJsonObject { put("client_id", credentials.clientId) }, null)
        if (!response.ok) throw TraktHttpException(response.code)
        val body = response.body!!.jsonObject
        TraktDeviceCode(
            deviceCode = body.string("device_code")!!,
            userCode = body.string("user_code")!!,
            verificationUrl = body.string("verification_url") ?: "https://trakt.tv/activate",
            expiresInSeconds = body.int("expires_in") ?: 600,
            intervalSeconds = body.int("interval") ?: 5,
        )
    }

    override suspend fun pollDeviceToken(profileId: String, code: TraktDeviceCode): TraktAuthPoll {
        val response = runCatching {
            client.post(
                "/oauth/device/token",
                buildJsonObject {
                    put("code", code.deviceCode)
                    put("client_id", credentials.clientId)
                    putSecret()
                },
                null,
            )
        }.getOrElse { return TraktAuthPoll.Pending }
        return when (response.code) {
            200 -> {
                val body = response.body?.jsonObject ?: return TraktAuthPoll.Failed("Trakt: respuesta vacía")
                val access = body.string("access_token") ?: return TraktAuthPoll.Failed("Trakt: sin token")
                val username = fetchUsername(access) ?: "Trakt"
                saveSession(profileId, body, username)
                profiles.profiles.value.firstOrNull { it.id == profileId }?.let { profiles.save(it.copy(traktUser = username)) }
                scope.launch {
                    uploadLocal(profileId)
                    if (profiles.active.value.id == profileId) syncActive(force = true)
                }
                TraktAuthPoll.Connected(username)
            }
            400 -> TraktAuthPoll.Pending
            429 -> TraktAuthPoll.SlowDown
            410 -> TraktAuthPoll.Expired
            418 -> TraktAuthPoll.Denied
            404 -> TraktAuthPoll.Failed(platform.text(TraktText.INVALID_CODE))
            409 -> TraktAuthPoll.Failed(platform.text(TraktText.CODE_ALREADY_USED))
            else -> TraktAuthPoll.Failed("Trakt HTTP ${response.code}")
        }
    }

    override suspend fun disconnect(profileId: String) {
        session(profileId)?.let { s ->
            runCatching {
                client.post(
                    "/oauth/revoke",
                    buildJsonObject {
                        put("token", s.accessToken)
                        put("client_id", credentials.clientId)
                        putSecret()
                    },
                    s.accessToken,
                )
            }
        }
        forget(profileId)
        syncPrefs.put(mapOf(listsKey(profileId) to null))
        if (profiles.active.value.id == profileId) _lists.value = emptyList()
    }

    override suspend fun recommendations(profileId: String, type: MediaType, limit: Int): List<String> {
        val token = validToken(profileId) ?: return emptyList()
        val kind = if (type == MediaType.MOVIE) "movies" else "shows"
        val response = client.get("/recommendations/$kind?limit=${limit.coerceIn(1, RECOMMENDATIONS_MAX)}", token)
        if (!response.ok) throw TraktHttpException(response.code)
        return (response.body as? JsonArray).orEmpty().mapNotNull { element ->
            (element as? JsonObject)?.obj("ids")?.int("tmdb")?.toString()
        }.distinct()
    }

    override suspend fun getRating(target: TraktRatingTarget): Int? {
        val token = validToken(profiles.active.value.id) ?: throw TraktHttpException(401)
        val kind = when (target) {
            is TraktRatingTarget.Movie -> "movies"
            is TraktRatingTarget.Show -> "shows"
            is TraktRatingTarget.Episode -> "episodes"
        }
        var page = 1
        while (true) {
            val response = client.get("/sync/ratings/$kind?page=$page&limit=$RATINGS_PAGE_LIMIT", token)
            if (!response.ok) throw TraktHttpException(response.code)
            val items = (response.body as? JsonArray).orEmpty()
            for (element in items) {
                val item = element as? JsonObject ?: continue
                if (item.matches(target)) return item.int("rating")?.takeIf { it in 1..10 }
            }
            if (items.size < RATINGS_PAGE_LIMIT) break
            page++
        }
        return null
    }

    override suspend fun setRating(target: TraktRatingTarget, rating: Int?) {
        require(rating == null || rating in 1..10) { "Trakt ratings must be between 1 and 10" }
        val token = validToken(profiles.active.value.id) ?: throw TraktHttpException(401)
        val path = if (rating == null) "/sync/ratings/remove" else "/sync/ratings"
        val response = client.post(path, ratingBody(target, rating), token)
        if (!response.ok) throw TraktHttpException(response.code)
    }

    override suspend fun history(from: Long, to: Long): List<YearPlay>? {
        val token = validToken(profiles.active.value.id) ?: return null
        val range = "start_at=${TraktClient.formatDate(from)}&end_at=${TraktClient.formatDate(to - 1)}&extended=full"
        return getAllPages("/sync/history", HISTORY_PAGE_LIMIT, token, extraQuery = range).mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val key = keyOf(item) ?: return@mapNotNull null
            val at = TraktClient.parseDate(item.string("watched_at")) ?: return@mapNotNull null
            val minutes = (runtimeMs(item) ?: 0L) / 60_000L
            YearPlay(key, at, minutes.toInt().takeIf { it > 0 } ?: item.obj("show")?.int("runtime") ?: 0)
        }
    }

    override fun syncActive(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSyncAttempt < MIN_SYNC_INTERVAL_MS) return
        lastSyncAttempt = now
        val profileId = profiles.active.value.id
        scope.launch {
            syncMutex.withLock {
                runCatching { pull(profileId, force) }
                    .onFailure { platform.log("Sincronización fallida: ${it.message}") }
            }
        }
    }

    private suspend fun pull(profileId: String, force: Boolean) {
        val token = validToken(profileId) ?: return
        val activities = client.get("/sync/last_activities", token)
        if (!activities.ok) throw TraktHttpException(activities.code)
        val marker = activities.body?.jsonObject?.string("all")
        val markerKey = "all_$profileId"
        val schemaKey = "watched_schema_$profileId"
        // Quien sincronizó con versiones anteriores solo recibió la primera página de vistos
        // (#24): hay que volver a descargar el historial aunque el marcador no haya cambiado.
        val outdatedSchema = syncPrefs.getLong(schemaKey) < WATCHED_SCHEMA
        if (!force && !outdatedSchema && marker != null && marker == syncPrefs.getString(markerKey)) return

        val local = progress.progress.value
        val incoming = HashMap<String, WatchProgress>()

        // 1) A medias (sync/playback).
        val remotePlayback = HashSet<String>()
        for (kind in listOf("movies", "episodes")) {
            val response = client.get("/sync/playback/$kind?extended=full", token)
            if (!response.ok) throw TraktHttpException(response.code)
            for (element in (response.body as? JsonArray).orEmpty()) {
                val item = element.jsonObject
                val key = keyOf(item) ?: continue
                val pausedAt = TraktClient.parseDate(item.string("paused_at")) ?: continue
                val fraction = ((item.double("progress") ?: continue) / 100.0).coerceIn(0.0, 1.0)
                item.long("id")?.let { playbackIds[key] = it }
                remotePlayback += key
                val mine = local[key]
                if (mine != null && mine.updatedAt >= pausedAt - CLOCK_SLACK_MS) continue
                val duration = mine?.durationMs?.takeIf { it > 1 } ?: runtimeMs(item) ?: continue
                incoming[key] = WatchProgress((fraction * duration).toLong(), duration, pausedAt)
            }
        }

        // Desde julio de 2026 Trakt pagina /sync/watched (#24): sin parámetros solo da 100
        // elementos y las series llegan sin temporadas salvo con extended=progress.
        addWatched(getAllPages("/sync/watched/movies", WATCHED_MOVIES_PAGE_LIMIT, token), local, incoming) { item ->
            listOf(keyOf(item) to item.string("last_watched_at"))
        }
        addWatched(
            getAllPages("/sync/watched/shows", WATCHED_SHOWS_PAGE_LIMIT, token, "extended=progress"),
            local,
            incoming,
        ) { item ->
            val showId = item.obj("show")?.obj("ids")?.int("tmdb") ?: return@addWatched emptyList()
            item.array("seasons").flatMap { season ->
                val s = season.jsonObject.int("number") ?: return@flatMap emptyList()
                season.jsonObject.array("episodes").mapNotNull { ep ->
                    val e = ep.jsonObject
                    // Con extended=progress pueden venir también episodios sin ver.
                    if (e["completed"]?.jsonPrimitive?.contentOrNull == "false") return@mapNotNull null
                    if ((e.int("plays") ?: 1) <= 0) return@mapNotNull null
                    e.int("number")?.let { WatchProgress.episodeKey(showId.toString(), s, it) } to e.string("last_watched_at")
                }
            }
        }

        val lastSync = syncPrefs.getLong("last_$profileId")
        val previousRemote = syncPrefs.getStringSet("remote_$profileId")
        val gone = local.filter { (key, p) ->
            p.isResumable && !p.finishedBefore && key in previousRemote && key !in remotePlayback && key !in incoming && p.updatedAt < lastSync
        }.keys

        val remoteList = ArrayList<MyListEntry>()
        for ((kind, type, field) in listOf(Triple("movies", MediaType.MOVIE, "movie"), Triple("shows", MediaType.TV, "show"))) {
            for (element in getAllPages("/sync/watchlist/$kind", WATCHLIST_PAGE_LIMIT, token)) {
                val item = element.jsonObject
                val id = item.obj(field)?.obj("ids")?.int("tmdb") ?: continue
                remoteList += MyListEntry(type, id.toString(), TraktClient.parseDate(item.string("listed_at")) ?: 0L)
            }
        }
        val remoteListKeys = remoteList.map { it.key }.toSet()
        val previousList = syncPrefs.getStringSet("wl_$profileId")
        val localList = myList.entries.value.map { it.key }.toSet()
        val listAdded = remoteList.filter { it.key !in localList }
        val listGone = localList.filter { it in previousList && it !in remoteListKeys }

        // Listas personales: si fallan, se queda lo que había y el resto de la sincronización sigue.
        val personalLists = runCatching { fetchPersonalLists(token) }
            .onFailure { platform.log("Listas personales: ${it.message}") }
            .getOrNull()

        if (profiles.active.value.id != profileId) return
        if (personalLists != null) {
            _lists.value = personalLists
            syncPrefs.put(mapOf(listsKey(profileId) to encodeLists(personalLists)))
        }
        progress.importRemote(incoming)
        progress.removeRemote(gone)
        myList.importRemote(listAdded, listGone)
        syncPrefs.put(
            mapOf(
                markerKey to marker,
                "last_$profileId" to System.currentTimeMillis(),
                "remote_$profileId" to HashSet(remotePlayback),
                "wl_$profileId" to HashSet(remoteListKeys),
                schemaKey to WATCHED_SCHEMA,
            ),
        )
        platform.log("Sincronizado: ${incoming.size} cambios, ${gone.size} quitados")
    }

    /**
     * Descarga todas las páginas de un listado de Trakt. Se guía por `X-Pagination-Page-Count`;
     * Trakt devuelve duplicados en páginas fuera de rango, así que nunca se pide más allá de ese
     * total. Sin cabecera se para con una página vacía, más corta que el límite aplicado o
     * idéntica a la anterior.
     */
    private suspend fun getAllPages(
        path: String,
        limit: Int,
        token: String,
        extraQuery: String? = null,
    ): List<JsonElement> {
        val all = ArrayList<JsonElement>()
        var previous: JsonArray? = null
        var page = 1
        while (page <= MAX_PAGES) {
            val query = buildString {
                append("page=").append(page).append("&limit=").append(limit)
                if (extraQuery != null) append('&').append(extraQuery)
            }
            val response = client.get("$path?$query", token)
            if (!response.ok) throw TraktHttpException(response.code)
            val items = response.body as? JsonArray ?: break
            if (items.isEmpty() || items == previous) break
            all.addAll(items)
            val pageCount = response.pageCount
            if (pageCount != null) {
                if (page >= pageCount) break
            } else if (items.size < (response.pageLimit ?: limit)) {
                break
            }
            previous = items
            page++
        }
        return all
    }

    /** Listas personales del usuario con sus películas y series (temporadas, episodios y personas no). */
    private suspend fun fetchPersonalLists(token: String): List<TraktPersonalList> {
        val response = client.get("/users/me/lists", token)
        if (!response.ok) throw TraktHttpException(response.code)
        return (response.body as? JsonArray).orEmpty().mapNotNull { element ->
            val list = element as? JsonObject ?: return@mapNotNull null
            val id = list.obj("ids")?.long("trakt") ?: return@mapNotNull null
            val name = list.string("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val entries = getAllPages("/users/me/lists/$id/items/movie,show", LIST_ITEMS_PAGE_LIMIT, token)
                .mapNotNull { item ->
                    val o = item as? JsonObject ?: return@mapNotNull null
                    val listedAt = TraktClient.parseDate(o.string("listed_at")) ?: 0L
                    o.obj("movie")?.obj("ids")?.int("tmdb")?.let { return@mapNotNull MyListEntry(MediaType.MOVIE, it.toString(), listedAt) }
                    o.obj("show")?.obj("ids")?.int("tmdb")?.let { MyListEntry(MediaType.TV, it.toString(), listedAt) }
                }
                .distinctBy { it.key }
            TraktPersonalList(id, name, entries)
        }.take(MAX_PERSONAL_LISTS)
    }

    override suspend fun setListed(listId: Long, type: MediaType, tmdbId: String, listed: Boolean): Boolean {
        val profileId = profiles.active.value.id
        val token = validToken(profileId) ?: return false
        val tmdb = tmdbId.toIntOrNull() ?: return false
        val kind = if (type == MediaType.MOVIE) "movies" else "shows"
        val path = "/users/me/lists/$listId/items" + if (listed) "" else "/remove"
        fun body(ids: JsonObject) = buildJsonObject {
            put(kind, buildJsonArray { add(buildJsonObject { put("ids", ids) }) })
        }
        var response = runCatching { client.post(path, body(buildJsonObject { put("tmdb", tmdb) }), token) }.getOrNull()
        // Trakt responde 201 aunque no reconozca el id: el título vuelve en "not_found"
        // y no se añade nada. En ese caso se busca su id de Trakt y se reintenta.
        if (response?.ok == true && listChangeCount(response.body, listed, kind) == 0 && hasNotFound(response.body)) {
            val traktId = resolveTraktId(type, tmdb, token)
            platform.log("Lista $listId: Trakt no reconoce tmdb $tmdb; id de Trakt: $traktId")
            if (traktId != null) {
                response = runCatching { client.post(path, body(buildJsonObject { put("trakt", traktId) }), token) }.getOrNull()
            }
        }
        val changed = response?.takeIf { it.ok }?.let { listChangeCount(it.body, listed, kind) }
        val stillMissing = response?.body?.let { hasNotFound(it) } ?: false
        // Quitar algo que ya no estaba también cuenta como hecho.
        val success = changed != null && (changed > 0 || (!listed && !stillMissing))
        platform.log("Lista $listId: ${if (listed) "añadir" else "quitar"} $type $tmdbId -> HTTP ${response?.code}, cambios=$changed, noEncontrado=$stillMissing")
        if (!success) return false
        val updated = _lists.value.map { list ->
            if (list.id != listId) return@map list
            val others = list.entries.filterNot { it.type == type && it.id == tmdbId }
            list.copy(entries = if (listed) others + MyListEntry(type, tmdbId, System.currentTimeMillis()) else others)
        }
        _lists.value = updated
        syncPrefs.put(mapOf(listsKey(profileId) to encodeLists(updated)))
        return true
    }

    /** Elementos añadidos (o ya existentes) / borrados según la respuesta de Trakt. */
    private fun listChangeCount(body: JsonElement?, listed: Boolean, kind: String): Int {
        val obj = body as? JsonObject ?: return 0
        fun count(section: String) = ((obj[section] as? JsonObject)?.get(kind) as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
        return if (listed) count("added") + count("existing") else count("deleted")
    }

    private fun hasNotFound(body: JsonElement?): Boolean {
        val notFound = (body as? JsonObject)?.get("not_found") as? JsonObject ?: return false
        return notFound.values.any { (it as? JsonArray)?.isNotEmpty() == true }
    }

    private suspend fun resolveTraktId(type: MediaType, tmdb: Int, token: String): Long? {
        val kind = if (type == MediaType.MOVIE) "movie" else "show"
        val response = runCatching { client.get("/search/tmdb/$tmdb?type=$kind", token) }.getOrNull() ?: return null
        if (!response.ok) return null
        return (response.body as? JsonArray)?.firstNotNullOfOrNull { hit ->
            val ids = ((hit as? JsonObject)?.get(kind) as? JsonObject)?.get("ids") as? JsonObject
            (ids?.get("trakt") as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        }
    }

    private fun listsKey(profileId: String) = "lists_$profileId"

    private fun readLists(profileId: String): List<TraktPersonalList> =
        runCatching { decodeLists(syncPrefs.getString(listsKey(profileId))) }.getOrDefault(emptyList())

    private fun encodeLists(lists: List<TraktPersonalList>): String = buildJsonArray {
        lists.forEach { list ->
            add(
                buildJsonObject {
                    put("id", list.id)
                    put("name", list.name)
                    put(
                        "entries",
                        buildJsonArray {
                            list.entries.forEach { e ->
                                add(
                                    buildJsonObject {
                                        put("type", e.type.name)
                                        put("id", e.id)
                                        put("at", e.addedAt)
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
    }.toString()

    private fun decodeLists(raw: String?): List<TraktPersonalList> {
        if (raw.isNullOrBlank()) return emptyList()
        return (json.parseToJsonElement(raw) as? JsonArray).orEmpty().mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            TraktPersonalList(
                id = o.long("id") ?: return@mapNotNull null,
                name = o.string("name") ?: return@mapNotNull null,
                entries = o.array("entries").mapNotNull { e ->
                    val eo = e as? JsonObject ?: return@mapNotNull null
                    val type = runCatching { MediaType.valueOf(eo.string("type").orEmpty()) }.getOrNull() ?: return@mapNotNull null
                    MyListEntry(type, eo.string("id") ?: return@mapNotNull null, eo.long("at") ?: 0L)
                },
            )
        }
    }

    private inline fun addWatched(
        elements: List<JsonElement>,
        local: Map<String, WatchProgress>,
        into: MutableMap<String, WatchProgress>,
        entries: (JsonObject) -> List<Pair<String?, String?>>,
    ) {
        for (element in elements) {
            for ((key, date) in entries(element.jsonObject)) {
                if (key == null) continue
                val at = TraktClient.parseDate(date) ?: continue
                val mine = local[key]
                if (mine != null && (mine.isWatched || mine.updatedAt >= at - CLOCK_SLACK_MS)) continue
                if (into[key]?.let { it.updatedAt >= at } == true) continue
                into[key] = WatchProgress(positionMs = 1, durationMs = 1, updatedAt = at) // 100 % = visto
            }
        }
    }

    private suspend fun uploadLocal(profileId: String) {
        val token = validToken(profileId) ?: return
        val all = platform.readAllProgress(profileId)
        runCatching {
            val watched = all.filter { it.value.isWatched }
            if (watched.isNotEmpty()) client.post("/sync/history", historyBody(watched), token)
            if (profiles.active.value.id == profileId && myList.entries.value.isNotEmpty()) {
                delay(POST_SPACING_MS)
                client.post("/sync/watchlist", watchlistBody(myList.entries.value.map { it.type to it.id }), token)
            }
            all.filter { it.value.isResumable }
                .entries.sortedByDescending { it.value.updatedAt }
                .take(MAX_UPLOAD_RESUMABLE)
                .forEach { (key, p) ->
                    delay(POST_SPACING_MS)
                    val item = itemBody(key) ?: return@forEach
                    client.post("/scrobble/pause", item.with("progress", JsonPrimitive(p.fraction * 100f)), token)
                }
        }.onFailure { platform.log("Subida inicial fallida: ${it.message}") }
    }

    private fun pushWatchlist(change: MyListChange) {
        val profileId = change.profileId
        if (session(profileId) == null) return
        val path = if (change.added) "/sync/watchlist" else "/sync/watchlist/remove"
        scope.launch {
            val token = validToken(profileId) ?: return@launch
            runCatching { client.post(path, watchlistBody(listOf(change.type to change.id)), token) }
                .onSuccess { if (!it.ok) platform.log("Watchlist $path: HTTP ${it.code}") }
                .onFailure { platform.log("Watchlist $path fallida: ${it.message}") }
        }
    }

    private fun ratingBody(target: TraktRatingTarget, rating: Int?): JsonObject {
        val ratedAt = rating?.let { TraktClient.formatDate(System.currentTimeMillis()) }
        fun media(tmdbId: String) = buildJsonObject {
            put("ids", buildJsonObject { put("tmdb", tmdbId.toIntOrNull() ?: error("Invalid TMDB id")) })
            rating?.let { put("rating", it) }
            ratedAt?.let { put("rated_at", it) }
        }
        return when (target) {
            is TraktRatingTarget.Movie -> buildJsonObject {
                put("movies", buildJsonArray { add(media(target.tmdbId)) })
            }
            is TraktRatingTarget.Show -> buildJsonObject {
                put("shows", buildJsonArray { add(media(target.tmdbId)) })
            }
            is TraktRatingTarget.Episode -> buildJsonObject {
                put("shows", buildJsonArray {
                    add(buildJsonObject {
                        put("ids", buildJsonObject {
                            put("tmdb", target.showTmdbId.toIntOrNull() ?: error("Invalid TMDB id"))
                        })
                        put("seasons", buildJsonArray {
                            add(buildJsonObject {
                                put("number", target.season)
                                put("episodes", buildJsonArray {
                                    add(buildJsonObject {
                                        put("number", target.episode)
                                        rating?.let { put("rating", it) }
                                        ratedAt?.let { put("rated_at", it) }
                                    })
                                })
                            })
                        })
                    })
                })
            }
        }
    }

    private fun JsonObject.matches(target: TraktRatingTarget): Boolean = when (target) {
        is TraktRatingTarget.Movie -> obj("movie")?.obj("ids")?.int("tmdb")?.toString() == target.tmdbId
        is TraktRatingTarget.Show -> obj("show")?.obj("ids")?.int("tmdb")?.toString() == target.tmdbId
        is TraktRatingTarget.Episode -> {
            val episode = obj("episode")
            obj("show")?.obj("ids")?.int("tmdb")?.toString() == target.showTmdbId &&
                episode?.int("season") == target.season && episode.int("number") == target.episode
        }
    }

    private fun watchlistBody(items: List<Pair<MediaType, String>>): JsonObject {
        fun list(type: MediaType) = buildJsonArray {
            items.filter { it.first == type }.mapNotNull { it.second.toIntOrNull() }.forEach { id ->
                add(buildJsonObject { put("ids", buildJsonObject { put("tmdb", id) }) })
            }
        }
        return buildJsonObject {
            put("movies", list(MediaType.MOVIE))
            put("shows", list(MediaType.TV))
        }
    }

    private fun historyBody(watched: Map<String, WatchProgress>): JsonObject {
        val movies = buildJsonArray {
            watched.forEach { (key, p) ->
                val id = key.removePrefix("movie:").takeIf { key.startsWith("movie:") }?.toIntOrNull() ?: return@forEach
                add(buildJsonObject {
                    put("ids", buildJsonObject { put("tmdb", id) })
                    put("watched_at", TraktClient.formatDate(p.updatedAt))
                })
            }
        }
        val episodes = watched.mapNotNull { (key, p) ->
            val parts = key.split(':')
            if (parts.size != 4 || parts[0] != "tv") return@mapNotNull null
            val show = parts[1].toIntOrNull() ?: return@mapNotNull null
            Triple(show, (parts[2].toIntOrNull() ?: return@mapNotNull null) to (parts[3].toIntOrNull() ?: return@mapNotNull null), p)
        }
        val shows = buildJsonArray {
            episodes.groupBy { it.first }.forEach { (show, eps) ->
                add(buildJsonObject {
                    put("ids", buildJsonObject { put("tmdb", show) })
                    put("seasons", buildJsonArray {
                        eps.groupBy { it.second.first }.forEach { (season, list) ->
                            add(buildJsonObject {
                                put("number", season)
                                put("episodes", buildJsonArray {
                                    list.forEach { (_, se, p) ->
                                        add(buildJsonObject {
                                            put("number", se.second)
                                            put("watched_at", TraktClient.formatDate(p.updatedAt))
                                        })
                                    }
                                })
                            })
                        }
                    })
                })
            }
        }
        return buildJsonObject {
            put("movies", movies)
            put("shows", shows)
        }
    }

    private suspend fun removePlayback(profileId: String, key: String) {
        val token = validToken(profileId) ?: return
        runCatching {
            val id = playbackIds.remove(key) ?: findPlaybackId(key, token) ?: return
            client.delete("/sync/playback/$id", token)
        }.onFailure { platform.log("No se pudo quitar de Trakt: ${it.message}") }
    }

    private suspend fun findPlaybackId(key: String, token: String): Long? {
        val kind = if (key.startsWith("movie:")) "movies" else "episodes"
        val response = client.get("/sync/playback/$kind", token)
        if (!response.ok) return null
        return (response.body as? JsonArray).orEmpty()
            .map { it.jsonObject }
            .firstOrNull { keyOf(it) == key }
            ?.long("id")
    }

    // ------------------------------------------------------------------ scrobble

    override fun scrobble(progressKey: String, fraction: Float, action: ScrobbleAction) {
        val profileId = profiles.active.value.id
        if (session(profileId) == null) return
        val item = itemBody(progressKey) ?: return
        val percent = (fraction * 100f).coerceIn(0f, 100f)
        scope.launch {
            scrobbleLocks.getOrPut(profileId) { Mutex() }.withLock {
                val token = validToken(profileId) ?: return@withLock
                val path = when (action) {
                    ScrobbleAction.START -> "/scrobble/start"
                    ScrobbleAction.PAUSE -> "/scrobble/pause"
                    ScrobbleAction.STOP -> "/scrobble/stop"
                }
                runCatching { client.post(path, item.with("progress", JsonPrimitive(percent)), token) }
                    .onSuccess { if (!it.ok && it.code != 409) platform.log("Scrobble $action: HTTP ${it.code}") }
                    .onFailure { platform.log("Scrobble $action fallido: ${it.message}") }
                playbackIds.remove(progressKey)
            }
        }
    }

    override fun setWatched(progressKeys: Collection<String>, watched: Boolean) {
        val profileId = profiles.active.value.id
        if (session(profileId) == null || progressKeys.isEmpty()) return
        val now = System.currentTimeMillis()
        val wasResumable = if (watched) progressKeys.filter { progress.progress.value[it]?.isResumable == true } else emptyList()
        val body = historyBody(progressKeys.associateWith { WatchProgress(positionMs = 1, durationMs = 1, updatedAt = now) })
        val path = if (watched) "/sync/history" else "/sync/history/remove"
        scope.launch {
            val token = validToken(profileId) ?: return@launch
            runCatching { client.post(path, body, token) }
                .onSuccess { if (!it.ok) platform.log("Historial $path: HTTP ${it.code}") }
                .onFailure { platform.log("Historial $path fallido: ${it.message}") }
            wasResumable.forEach { key ->
                delay(POST_SPACING_MS)
                removePlayback(profileId, key)
            }
        }
    }

    private fun itemBody(key: String): JsonObject? {
        val parts = key.split(':')
        return when {
            parts.size == 2 && parts[0] == "movie" -> {
                val id = parts[1].toIntOrNull() ?: return null
                buildJsonObject { put("movie", buildJsonObject { put("ids", buildJsonObject { put("tmdb", id) }) }) }
            }
            parts.size == 4 && parts[0] == "tv" -> {
                val id = parts[1].toIntOrNull() ?: return null
                val season = parts[2].toIntOrNull() ?: return null
                val episode = parts[3].toIntOrNull() ?: return null
                buildJsonObject {
                    put("show", buildJsonObject { put("ids", buildJsonObject { put("tmdb", id) }) })
                    put("episode", buildJsonObject {
                        put("season", season)
                        put("number", episode)
                    })
                }
            }
            else -> null
        }
    }

    private fun keyOf(item: JsonObject): String? {
        item.obj("movie")?.obj("ids")?.int("tmdb")?.let { return WatchProgress.movieKey(it.toString()) }
        val show = item.obj("show")?.obj("ids")?.int("tmdb") ?: return null
        val episode = item.obj("episode") ?: return null
        return WatchProgress.episodeKey(show.toString(), episode.int("season") ?: return null, episode.int("number") ?: return null)
    }

    private fun runtimeMs(item: JsonObject): Long? {
        val minutes = (item.obj("episode") ?: item.obj("movie"))?.int("runtime") ?: return null
        return if (minutes > 0) minutes * 60_000L else null
    }

    // ------------------------------------------------------------------ tokens

    private fun session(profileId: String): TraktSession? =
        platform.secret(TraktSession.storeKey(profileId))?.let { raw ->
            runCatching { json.decodeFromString(TraktSession.serializer(), raw) }.getOrNull()
        }

    private fun saveSession(profileId: String, body: JsonObject, username: String) {
        val createdAt = body.long("created_at")?.times(1000) ?: System.currentTimeMillis()
        val session = TraktSession(
            accessToken = body.string("access_token")!!,
            refreshToken = body.string("refresh_token").orEmpty(),
            expiresAt = createdAt + (body.long("expires_in") ?: DEFAULT_EXPIRES_S) * 1000,
            username = username,
        )
        platform.setSecret(TraktSession.storeKey(profileId), json.encodeToString(TraktSession.serializer(), session))
    }

    private suspend fun validToken(profileId: String): String? = tokenLocks.getOrPut(profileId) { Mutex() }.withLock {
        // Otro pudo renovar mientras esperábamos: se vuelve a leer ya dentro del candado.
        val s = session(profileId) ?: return@withLock null
        if (s.expiresAt - System.currentTimeMillis() > REFRESH_MARGIN_MS) return@withLock s.accessToken
        val response = runCatching {
            client.post(
                "/oauth/token",
                buildJsonObject {
                    put("refresh_token", s.refreshToken)
                    put("client_id", credentials.clientId)
                    putSecret()
                    put("redirect_uri", credentials.redirectUri)
                    put("grant_type", "refresh_token")
                },
                null,
            )
        }.getOrElse { return@withLock s.accessToken.takeIf { s.expiresAt > System.currentTimeMillis() } }
        when {
            response.ok -> {
                // El refresh token es de un solo uso: se guarda siempre el nuevo.
                saveSession(profileId, response.body!!.jsonObject, s.username)
                session(profileId)?.accessToken
            }
            // Solo se olvida si la respuesta corresponde a la sesión que sigue guardada. Una respuesta
            // antigua no puede borrar una sesión renovada o enlazada mientras estaba en vuelo.
            response.code == 400 || response.code == 401 -> {
                val current = session(profileId)
                if (current?.refreshToken == s.refreshToken) {
                    forget(profileId)
                    null
                } else {
                    current?.takeIf { it.expiresAt > System.currentTimeMillis() }?.accessToken
                }
            }
            else -> s.accessToken.takeIf { s.expiresAt > System.currentTimeMillis() }
        }
    }

    private fun forget(profileId: String) {
        platform.clearTrakt(profileId)
        profiles.profiles.value.firstOrNull { it.id == profileId }?.let { profiles.save(it.copy(traktUser = null)) }
    }

    private suspend fun fetchUsername(token: String): String? = runCatching {
        client.get("/users/settings", token).body?.jsonObject?.obj("user")?.string("username")
    }.getOrNull()

    private companion object {
        const val MIN_SYNC_INTERVAL_MS = 2 * 60_000L
        const val REFRESH_MARGIN_MS = 60 * 60_000L
        const val DEFAULT_EXPIRES_S = 24 * 3_600L
        const val CLOCK_SLACK_MS = 2_000L
        const val POST_SPACING_MS = 1_100L
        const val MAX_UPLOAD_RESUMABLE = 20
        const val RECOMMENDATIONS_MAX = 100
        const val RATINGS_PAGE_LIMIT = 1000
        const val WATCHED_MOVIES_PAGE_LIMIT = 250
        const val WATCHED_SHOWS_PAGE_LIMIT = 100 // extended=progress está limitado a 100
        const val WATCHLIST_PAGE_LIMIT = 250
        const val HISTORY_PAGE_LIMIT = 250
        const val MAX_PAGES = 400
        const val LIST_ITEMS_PAGE_LIMIT = 250
        const val MAX_PERSONAL_LISTS = 20

        /** Sube cuando cambia cómo se descargan los vistos y hay que forzar una resincronización. */
        const val WATCHED_SCHEMA = 3L // 3: listas personales
    }
}

// ------------------------------------------------------------------ JSON
private fun JsonObject.obj(name: String): JsonObject? = (this[name] as? JsonObject)
private fun JsonObject.array(name: String): JsonArray = (this[name] as? JsonArray) ?: JsonArray(emptyList())
private fun JsonObject.prim(name: String): JsonPrimitive? = this[name] as? JsonPrimitive
private fun JsonObject.string(name: String): String? = prim(name)?.contentOrNull
private fun JsonObject.int(name: String): Int? = prim(name)?.intOrNull
private fun JsonObject.long(name: String): Long? = prim(name)?.longOrNull
private fun JsonObject.double(name: String): Double? = prim(name)?.doubleOrNull
private fun JsonObject.with(name: String, value: JsonElement) = JsonObject(this + (name to value))

/** Textos que la sincronización enseña al usuario (cada plataforma los da en su idioma). */
enum class TraktText { NOT_CONFIGURED, INVALID_CODE, CODE_ALREADY_USED }

/** Preferencias de la sincronización (marcas de la última vez): SharedPreferences en la tele, un JSON en escritorio. */
interface TraktPrefs {
    fun getString(key: String): String?
    fun getLong(key: String): Long
    fun getStringSet(key: String): Set<String>

    /** Guarda de golpe: String, Long o Set<String>; null borra la clave. */
    fun put(values: Map<String, Any?>)
}

/** Lo que [TraktSync] necesita de la plataforma. */
interface TraktPlatform {
    val syncPrefs: TraktPrefs
    fun secret(key: String): String?
    fun setSecret(key: String, value: String?)

    /** Todo el progreso guardado de un perfil (aunque no sea el activo), con claves "movie:id" / "tv:id:t:e". */
    fun readAllProgress(profileId: String): Map<String, com.shieldstream.tv.model.WatchProgress>

    /** Olvida la sesión de Trakt de un perfil y sus marcas de sincronización. */
    fun clearTrakt(profileId: String)
    fun text(text: TraktText): String
    fun log(message: String)
}

/** Claves de las marcas de sincronización de un perfil (para borrarlas al desconectar). */
fun traktSyncKeys(profileId: String) = 
    listOf("all_$profileId", "last_$profileId", "remote_$profileId", "wl_$profileId", "lists_$profileId", "watched_schema_$profileId")
