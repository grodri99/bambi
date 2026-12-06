@file:OptIn(ExperimentalMaterial3Api::class)

package bambi.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.network.dto.TmdbEpisodeDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Datos que se conservan al ir a una ficha y volver (para no recargar ni perder el scroll). */
class HomeCache {
    var rows by mutableStateOf<List<PosterRow>?>(null)
    var loadedKey by mutableStateOf("")
    val listState = LazyListState()
}

class SearchCache {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Poster>>(emptyList())
}

private val Green = Color(0xFF46D369)

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun PosterCard(p: Poster, onOpen: (Poster) -> Unit) {
    Column(Modifier.width(150.dp).clickable { onOpen(p) }) {
        RemoteImage(
            TmdbImages.poster(p.poster),
            Modifier.size(width = 150.dp, height = 225.dp).clip(RoundedCornerShape(8.dp)),
        )
        Spacer(Modifier.height(6.dp))
        Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        val meta = listOfNotNull(
            p.year.ifBlank { null },
            if (p.rating > 0) "★ " + "%.1f".format(p.rating) else null,
        ).joinToString("   ")
        Text(meta, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    }
}

@Composable
fun HomeScreen(config: AppConfig, cache: HomeCache, onOpen: (Poster) -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(config.tmdbKey) {
        if (cache.rows == null || cache.loadedKey != config.tmdbKey) {
            error = null
            cache.rows = null
            try {
                cache.rows = Repo.home(config.tmdbKey)
                cache.loadedKey = config.tmdbKey
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = Repo.explain(e)
            }
        }
    }
    val err = error
    val rows = cache.rows
    when {
        err != null -> Message(err)
        rows == null -> Loading()
        else -> LazyColumn(
            state = cache.listState,
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            items(rows) { row ->
                Column {
                    Text(row.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(row.items) { poster -> PosterCard(poster, onOpen) }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(config: AppConfig, cache: SearchCache, onOpen: (Poster) -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(cache.query) {
        val q = cache.query.trim()
        if (q.length < 2) {
            cache.results = emptyList()
            error = null
            loading = false
        } else {
            delay(450)
            loading = true
            error = null
            try {
                cache.results = Repo.search(config.tmdbKey, q)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = Repo.explain(e)
            }
            loading = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = cache.query,
            onValueChange = { cache.query = it },
            label = { Text("Buscar películas y series") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(20.dp),
        )
        val err = error
        when {
            err != null -> Message(err)
            loading -> Loading()
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                gridItems(cache.results) { poster -> PosterCard(poster, onOpen) }
            }
        }
    }
}

private data class StreamRequest(val season: Int?, val episode: Int?, val label: String)

@Composable
fun DetailScreen(base: Poster, config: AppConfig) {
    var detail by remember(base) { mutableStateOf<Detail?>(null) }
    var error by remember(base) { mutableStateOf<String?>(null) }
    var request by remember(base) { mutableStateOf<StreamRequest?>(null) }
    LaunchedEffect(base) {
        try {
            detail = Repo.detail(base, config.tmdbKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = Repo.explain(e)
        }
    }
    val d = detail
    val poster = d?.poster ?: base
    val err = error

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        RemoteImage(
            TmdbImages.backdrop(poster.backdrop ?: poster.poster),
            Modifier.fillMaxWidth().height(300.dp),
        )
        Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            RemoteImage(
                TmdbImages.poster(poster.poster),
                Modifier.size(width = 200.dp, height = 300.dp).clip(RoundedCornerShape(10.dp)),
            )
            Column(Modifier.weight(1f)) {
                Text(poster.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                val meta = listOfNotNull(
                    if (poster.isTv) "Serie" else "Película",
                    poster.year.ifBlank { null },
                    if (poster.rating > 0) "★ " + "%.1f".format(poster.rating) else null,
                    d?.genres?.ifBlank { null },
                ).joinToString("  ·  ")
                Text(meta, style = MaterialTheme.typography.bodyMedium, color = Green)
                d?.tagline?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, fontStyle = FontStyle.Italic, color = Color.Gray)
                }
                Spacer(Modifier.height(12.dp))
                Text(poster.overview, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(18.dp))
                when {
                    err != null -> Text(err, color = MaterialTheme.colorScheme.error)
                    d == null -> CircularProgressIndicator()
                    !poster.isTv -> Button(onClick = { request = StreamRequest(null, null, poster.title) }) {
                        Text("Ver fuentes")
                    }
                }
            }
        }
        if (d != null && poster.isTv) {
            SeasonsSection(poster.id, d.seasons, config) { season, episode, label ->
                request = StreamRequest(season, episode, label)
            }
        }
        val req = request
        if (d != null && req != null) {
            SourcesPanel(req, d.imdbId, config)
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun SeasonsSection(
    tvId: Int,
    seasons: List<Int>,
    config: AppConfig,
    onEpisode: (Int, Int, String) -> Unit,
) {
    var selected by remember(tvId) { mutableIntStateOf(seasons.firstOrNull() ?: 1) }
    var episodes by remember(tvId, selected) { mutableStateOf<List<TmdbEpisodeDto>?>(null) }
    var error by remember(tvId, selected) { mutableStateOf<String?>(null) }
    LaunchedEffect(tvId, selected) {
        try {
            episodes = Repo.episodes(tvId, selected, config.tmdbKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = Repo.explain(e)
        }
    }
    Column(Modifier.padding(horizontal = 24.dp)) {
        Text("Temporadas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            seasons.forEach { s ->
                if (s == selected) {
                    Button(onClick = { selected = s }) { Text("T$s") }
                } else {
                    OutlinedButton(onClick = { selected = s }) { Text("T$s") }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        val err = error
        val list = episodes
        when {
            err != null -> Text(err, color = MaterialTheme.colorScheme.error)
            list == null -> CircularProgressIndicator()
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { ep ->
                    Card(
                        Modifier.fillMaxWidth().clickable {
                            onEpisode(selected, ep.episode_number, "T$selected E${ep.episode_number}")
                        },
                    ) {
                        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            RemoteImage(
                                TmdbImages.still(ep.still_path),
                                Modifier.size(width = 160.dp, height = 90.dp).clip(RoundedCornerShape(6.dp)),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${ep.episode_number}. ${ep.name}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    ep.overview,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourcesPanel(request: StreamRequest, imdbId: String?, config: AppConfig) {
    var options by remember(request) { mutableStateOf<List<StreamOption>?>(null) }
    var error by remember(request) { mutableStateOf<String?>(null) }
    var info by remember(request) { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if (imdbId == null) {
            error = "No encuentro el identificador IMDb de este título."
        } else if (config.realDebridToken.isBlank()) {
            error = "Falta tu token de Real-Debrid. Añádelo en Ajustes."
        } else {
            try {
                options = Repo.streams(imdbId, request.season, request.episode, config.realDebridToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = Repo.explain(e)
            }
        }
    }
    Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Fuentes · ${request.label}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        val err = error
        val list = options
        when {
            err != null -> Text(err, color = MaterialTheme.colorScheme.error)
            list == null -> CircularProgressIndicator()
            list.isEmpty() -> Text("No hay fuentes disponibles para este título.")
            else -> {
                info?.let { Text(it, color = Green) }
                list.sortedByDescending { it.cached }.forEach { option ->
                    Card(
                        Modifier.fillMaxWidth().clickable {
                            info = ExternalPlayer.open(option.url, config.player)
                                .fold({ "Abierto en $it" }, { it.message ?: "No se pudo abrir el reproductor." })
                        },
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(option.name, fontWeight = FontWeight.Bold)
                            if (option.detail.isNotBlank()) {
                                Text(option.detail, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            }
                            Text(
                                if (option.cached) "⚡ En caché: empieza al instante" else "Descarga en Real-Debrid: puede tardar",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (option.cached) Green else Color(0xFFFFB020),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(config: AppConfig, onSave: (AppConfig) -> Unit) {
    var tmdb by remember { mutableStateOf(config.tmdbKey) }
    var debrid by remember { mutableStateOf(config.realDebridToken) }
    var player by remember { mutableStateOf(config.player) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Ajustes", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Las claves se guardan solo en este Mac, en tu carpeta de usuario.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray,
            )

            OutlinedTextField(
                value = tmdb,
                onValueChange = { tmdb = it },
                label = { Text("Clave de TMDB (API key)") },
                supportingText = { Text("Se pide gratis en themoviedb.org/settings/api") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = debrid,
                onValueChange = { debrid = it },
                label = { Text("Token de Real-Debrid") },
                supportingText = { Text("Lo encuentras en real-debrid.com/apitoken") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Reproductor de vídeo", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            listOf(
                "auto" to "Automático (IINA si está instalado; si no, VLC)",
                "iina" to "IINA",
                "vlc" to "VLC",
            ).forEach { (key, label) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { player = key },
                ) {
                    RadioButton(selected = player == key, onClick = { player = key })
                    Text(label)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = {
                    scope.launch {
                        status = "Comprobando…"
                        status = try {
                            val user = Net.realDebrid.user("Bearer " + debrid.trim())
                            "Real-Debrid correcto: ${user.username}"
                        } catch (e: Exception) {
                            "Real-Debrid: " + Repo.explain(e)
                        }
                    }
                }) { Text("Probar Real-Debrid") }
                Button(onClick = {
                    onSave(AppConfig(tmdb.trim(), debrid.trim(), player))
                }) { Text("Guardar") }
            }
            status?.let { Text(it) }
        }
    }
}
