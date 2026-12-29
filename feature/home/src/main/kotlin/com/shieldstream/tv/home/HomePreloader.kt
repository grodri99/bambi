package com.shieldstream.tv.home

import android.content.Context
import android.util.Log
import coil.ImageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.AppSkin
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.Profile
import com.shieldstream.tv.ui.component.LandscapeHeight
import com.shieldstream.tv.ui.component.LandscapeWidth
import com.shieldstream.tv.ui.component.PosterWidth
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Prepara el Inicio mientras se ve la intro y el "¿Quién está viendo?": pide las filas y los destacados (que quedan
 * en la caché del catálogo) y descarga las imágenes en el tamaño en que se pintan. Así, al entrar, todo aparece ya
 * dibujado en vez de ir llenándose póster a póster.
 *
 * Orden: primero lo que se ve nada más entrar (fondos de los destacados y las primeras filas), que es lo que marca
 * "listo"; después el resto de carátulas y las pestañas de Series y Películas, solo a disco.
 */
@Singleton
class HomePreloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: CatalogRepository,
    private val settings: SettingsRepository,
    private val profiles: ProfileRepository,
    private val imageLoader: ImageLoader,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val readyFor = MutableStateFlow<String?>(null)
    private var job: Job? = null
    private var jobKey: String? = null
    @Volatile private var pendingRefresh = false
    private val _refreshed = MutableStateFlow(0)
    private val uiBusy = MutableStateFlow(false)

    /**
     * Mientras haya una animación delicada en pantalla (la intro), lo que no corre prisa (el resto de carátulas y las
     * otras pestañas) espera: decodificar muchas imágenes a la vez le quita CPU al dibujo y la animación da tirones.
     */
    fun setUiBusy(busy: Boolean) {
        uiBusy.value = busy
    }

    /** Sube cada vez que una recarga ([refresh]) deja el Inicio renovado: el Inicio abierto se actualiza. */
    val refreshed: StateFlow<Int> = _refreshed

    /** Empieza (o sigue) la precarga para el perfil activo. Se puede llamar las veces que haga falta. */
    fun start() {
        val key = keyFor(profiles.active.value)
        synchronized(this) {
            if (readyFor.value == key) return
            if (jobKey == key && job?.isActive == true) return
            job?.cancel()
            jobKey = key
            job = scope.launch { preload(key) }
        }
    }

    /**
     * Vuelve a pedir filas, destacados y carátulas aunque ya estuvieran (tras mucho rato fuera de la app):
     * lo guardado con más de 30 minutos ya no se enseña, se espera a lo nuevo.
     */
    fun refresh() {
        catalog.invalidateHome()
        synchronized(this) {
            job?.cancel()
            job = null
            jobKey = null
            readyFor.value = null
            pendingRefresh = true
        }
        start()
    }

    /** El Inicio del perfil activo ya está preparado. */
    fun isReady(): Boolean = readyFor.value == keyFor(profiles.active.value)

    /** Espera a que esté preparado, como mucho [timeoutMs]. Devuelve si llegó a tiempo. */
    suspend fun awaitReady(timeoutMs: Long): Boolean {
        start()
        val key = keyFor(profiles.active.value)
        return withTimeoutOrNull(timeoutMs) { readyFor.first { it == key } } != null
    }

    // Los perfiles infantiles tienen otro catálogo; el resto comparte el mismo.
    private fun keyFor(profile: Profile) = "${if (profile.kids) "kids${profile.kidsMaxAge}" else "all"}_${Lang.current.name}"

    private suspend fun preload(key: String) {
        val startedAt = System.currentTimeMillis()
        val limit = settings.homeRowItemLimit.first()
        val sizes = Sizes(context, settings.lightweightUiEnabled, settings.highResBackdropsEnabled, posters = settings.currentSkin == AppSkin.CLASSIC)
        try {
            val (featured, rows) = load(HomeFilter.ALL, limit)
            // Lo que se ve al entrar: los primeros destacados y las primeras filas.
            val essential = firstScreen(featured, rows, sizes)
            val logos = scope.launch { warmFacts(rows) }
            // Pocas a la vez: esto coincide con la intro y decodificar muchas imágenes grandes en paralelo le quita
            // CPU al dibujo (el gato daría tirones).
            withTimeoutOrNull(ESSENTIAL_TIMEOUT_MS) { fetchAll(essential, memory = true, parallel = INTRO_PARALLEL_DOWNLOADS) }
            withTimeoutOrNull(LOGOS_TIMEOUT_MS) { logos.join() }
            readyFor.value = key
            if (pendingRefresh) {
                pendingRefresh = false
                _refreshed.value += 1
            }
            Log.d(TAG, "Inicio listo en ${System.currentTimeMillis() - startedAt} ms (${essential.size} imágenes)")

            // Resto, sin prisa y solo a disco (para no echar de la memoria lo que se va a ver primero), y cuando la
            // intro haya terminado.
            uiBusy.first { !it }
            fetchAll(rows.flatMap { row -> row.items.mapNotNull { sizes.card(it) } }, memory = false)
            for (other in listOf(HomeFilter.TV, HomeFilter.MOVIES)) {
                val (f, r) = load(other, limit)
                fetchAll(firstScreen(f, r, sizes), memory = false)
            }
            Log.d(TAG, "Precarga completa en ${System.currentTimeMillis() - startedAt} ms")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Si algo falla, el Inicio carga como siempre; no se bloquea la entrada.
            Log.w(TAG, "Precarga fallida: ${e.message}")
            readyFor.value = key
        }
    }

    private suspend fun load(filter: HomeFilter, limit: Int): Pair<List<FeaturedItem>, List<CatalogRow>> = coroutineScope {
        val featured = async { runCatching { catalog.getFeatured(filter) }.getOrDefault(emptyList()) }
        val rows = async { runCatching { catalog.getHome(filter, limit) }.getOrDefault(emptyList()) }
        featured.await() to rows.await()
    }

    private fun firstScreen(featured: List<FeaturedItem>, rows: List<CatalogRow>, sizes: Sizes): List<ImageRequest> = buildList {
        featured.take(FIRST_FEATURED).forEach { f ->
            sizes.backdrop(f.item.backdropUrl)?.let(::add)
            f.logoUrl?.let { add(sizes.logo(it)) }
        }
        rows.take(FIRST_ROWS).forEach { row ->
            row.items.take(FIRST_POSTERS).forEach { item -> sizes.card(item)?.let(::add) }
        }
    }

    /** Logos y datos de las primeras carátulas: así salen ya con su logo. Quedan guardados de una vez para otra. */
    private suspend fun warmFacts(rows: List<CatalogRow>) = coroutineScope {
        val gate = Semaphore(PARALLEL_DOWNLOADS)
        rows.take(FIRST_ROWS).flatMap { it.items.take(FIRST_POSTERS) }.distinctBy { it.key }.forEach { item ->
            launch { gate.withPermit { runCatching { catalog.titleFacts(item) } } }
        }
    }

    private suspend fun fetchAll(requests: List<ImageRequest>, memory: Boolean, parallel: Int = PARALLEL_DOWNLOADS) = coroutineScope {
        val gate = Semaphore(parallel)
        requests.distinctBy { it.data }.map { base ->
            async {
                gate.withPermit {
                    val request = if (memory) base else base.newBuilder().memoryCachePolicy(CachePolicy.DISABLED).build()
                    runCatching { imageLoader.execute(request) }
                }
            }
        }.awaitAll()
    }

    /** Tamaños en píxeles en los que se pintan las imágenes (así la versión guardada sirve tal cual). */
    private class Sizes(
        private val context: Context,
        private val lightweight: Boolean,
        private val highRes: Boolean,
        /** Carátulas verticales (tema Clásico). */
        private val posters: Boolean,
    ) {
        private val metrics = context.resources.displayMetrics
        private val cardW = ((if (posters) PosterWidth else LandscapeWidth).value * metrics.density).roundToInt()
        private val cardH = ((if (posters) PosterWidth * 1.5f else LandscapeHeight).value * metrics.density).roundToInt()
        private val screenW = metrics.widthPixels
        private val screenH = metrics.heightPixels

        // Sin bitmaps "hardware": crearlos ocupa el hilo de dibujo (RenderThread) y la intro, que se está viendo
        // mientras tanto, daría tirones. El Inicio los usa igual (se suben a la GPU al pintarse).
        fun card(item: CatalogItem): ImageRequest? = (BackdropUrls.card(item.backdropUrl, lightweight).takeIf { !posters } ?: item.posterUrl)?.let {
            ImageRequest.Builder(context).data(it).size(cardW, cardH).scale(Scale.FILL).allowHardware(false).build()
        }

        fun backdrop(url: String?): ImageRequest? = BackdropUrls.fullScreen(url, lightweight, highRes)?.let {
            ImageRequest.Builder(context).data(it).size(screenW, screenH).allowHardware(false).build()
        }

        fun logo(url: String): ImageRequest =
            ImageRequest.Builder(context).data(url).size((screenW * 0.4f).roundToInt(), (screenH * 0.2f).roundToInt()).allowHardware(false).build()
    }

    private companion object {
        const val TAG = "HomePreloader"
        const val ESSENTIAL_TIMEOUT_MS = 6_000L
        const val FIRST_FEATURED = 3
        const val LOGOS_TIMEOUT_MS = 1_500L
        const val FIRST_ROWS = 4
        const val FIRST_POSTERS = 7
        const val PARALLEL_DOWNLOADS = 6
        const val INTRO_PARALLEL_DOWNLOADS = 3
    }
}
