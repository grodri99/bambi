package com.shieldstream.tv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.domain.StremioAddons
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.AppSkin
import com.shieldstream.tv.model.AudioCodec
import com.shieldstream.tv.model.EqualizerPreset
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Secciones de Ajustes, con los nombres y el orden de la tele. */
enum class SettingsTab(val label: String) {
    ACCOUNT("Cuentas y claves"),
    SOURCES("Fuentes"),
    LOOK("Apariencia"),
    HOME("Inicio"),
    PLAYBACK("Reproducción"),
    AUDIO("Audio y subtítulos"),
    DOWNLOADS("Descargas y avisos"),
    NEARBY("Otras teles"),
    ABOUT("Sistema"),
}

private val Green = Color(0xFF46D369)
private val Amber = Color(0xFFF5B83D)
private val Red = Color(0xFFFF5A5F)

/** La explicación de abajo: la de la fila que tiene el puntero o el foco. */
@Stable
private class SettingsHelp {
    var text by mutableStateOf("")
}

private val LocalHelp = staticCompositionLocalOf { SettingsHelp() }

/** Un ajuste, o el título de un grupo ([row] nulo). */
private class Entry(val key: String, val row: (@Composable () -> Unit)?)

private class Entries {
    val list = mutableListOf<Entry>()
    fun group(title: String) { list += Entry(title, null) }
    fun row(key: String, content: @Composable () -> Unit) { list += Entry(key, content) }
}

/**
 * Ajustes como en la tele: a toda pantalla, las secciones a la izquierda y, a la derecha, una fila por ajuste con su
 * valor. Lo que hace cada uno se explica abajo y lo que se elige sale en un panel por la derecha. Se guarda al momento.
 */
@Composable
fun SettingsScreen(
    config: ConfigStore,
    repository: DesktopRepository,
    onDone: () -> Unit,
    profile: DesktopProfile? = null,
    trakt: TraktManager? = null,
    requests: RequestStore? = null,
    profiles: ProfileStore? = null,
    update: Updater.Update? = null,
    downloads: DownloadManager? = null,
    onSetup: () -> Unit = {},
) {
    var draft by remember { mutableStateOf(config.current) }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var keys by remember { mutableStateOf<KeysCheck?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var checkJob by remember { mutableStateOf<Job?>(null) }
    fun checkKeys(cfg: DesktopConfig) {
        checkJob?.cancel()
        checking = true
        checkJob = scope.launch {
            keys = runCatching { withContext(Dispatchers.IO) { repository.checkKeys(cfg) } }.getOrNull()
            checking = false
        }
    }
    fun update(next: DesktopConfig) {
        if (next.tmdbKey != draft.tmdbKey) HomeCache.clear()
        if (next.tmdbKey != draft.tmdbKey || next.debridKey != draft.debridKey || next.debrid != draft.debrid) keys = null
        draft = next
        saveError = runCatching { config.save(next) }.exceptionOrNull()
            ?.let { "No se han podido guardar los ajustes (${it.message}). Revisa ${ConfigStore.defaultFile()}." }
    }
    LaunchedEffect(draft.tmdbKey, draft.debridKey, draft.debrid) {
        if (draft.tmdbKey.isBlank() && draft.debridKey.isBlank()) { keys = null; return@LaunchedEffect }
        checkKeys(draft)
    }
    var mpvFound by remember { mutableStateOf<String?>("") }
    LaunchedEffect(draft.mpvPath) { mpvFound = withContext(Dispatchers.IO) { MpvPlayer.find(draft.mpvPath) } }

    // Los paneles se quedan abiertos mientras se cambian cosas: siempre con el perfil tal como está ahora.
    val me by rememberUpdatedState(profile)
    val panels = remember { SidePanels() }
    val help = remember { SettingsHelp() }
    val tabs = SettingsTab.entries.filter { it != SettingsTab.HOME || (profile != null && profiles != null) }
    var tab by remember { mutableStateOf(SettingsTourHook.tab ?: SettingsTab.ACCOUNT) }

    val entries = Entries().apply {
        when (tab) {
            SettingsTab.ACCOUNT -> {
                group("Servicio debrid")
                row("debrid") {
                    ChoiceSetting(
                        "Servicio en uso", "Las fuentes llegan ya resueltas con tu servicio. Cada uno guarda su clave: puedes cambiar de uno a otro.",
                        DebridService.entries.map { Choice(it.title) }, DebridService.entries.indexOf(draft.debridService),
                    ) { update(draft.withDebrid(DebridService.entries[it])) }
                }
                row("debrid_key") {
                    val service = draft.debridService
                    KeySetting(
                        service.title, logoOf(service), "Con él se reproduce.", draft.debridKey, keyPage(service), required = true,
                        status = { keys?.debrid }, checking = { checking },
                        extra = if (service == DebridService.ALLDEBRID) { { AllDebridConnect { key -> update(draft.copy(debridKey = key)) } } } else null,
                        current = { draft.debridKey },
                    ) { update(draft.copy(debridKey = it)) }
                }
                val spare = DebridService.entries.filter { it != draft.debridService }
                row("backup") {
                    ChoiceSetting(
                        "Servicio debrid de reserva", "Si el principal falla con una fuente, Bambi pide la misma a este. Hace falta su clave.",
                        listOf(Choice("Ninguno")) + spare.map { Choice(it.title) }, spare.indexOf(draft.backupService) + 1,
                    ) { update(draft.copy(backupDebrid = spare.getOrNull(it - 1)?.name.orEmpty(), backupKey = "")) }
                }
                draft.backupService?.takeIf { it != draft.debridService }?.let { service ->
                    row("backup_key") {
                        KeySetting(service.title, logoOf(service), "De reserva: solo se usa si falla el principal.", draft.backupKey, keyPage(service), required = true, current = { draft.backupKey }) {
                            update(draft.copy(backupKey = it))
                        }
                    }
                }
                group("Otros servicios")
                row("tmdb") {
                    KeySetting(
                        "TMDB", "TM" to Color(0xFF01B4E4), "Carátulas, fichas y el catálogo. Gratis en themoviedb.org → Ajustes → API.", draft.tmdbKey, TMDB_KEY_PAGE, required = true,
                        status = { keys?.tmdb }, checking = { checking }, current = { draft.tmdbKey },
                    ) { update(draft.copy(tmdbKey = it)) }
                }
                row("trakt") {
                    val connected = me != null && trakt?.isConnected(me!!) == true
                    OpenSetting(
                        "Trakt",
                        "Sincroniza lo que ves, por dónde vas y Mi lista con la tele y con otros PC, por perfil." + if (connected) "\n«${me?.name}» está conectado como ${me?.traktUser}." else "",
                        value = if (connected) "Conectado" else "Sin conectar", dot = if (connected) Green else null, logo = "TK" to Color(0xFFED1C24),
                    ) { origin -> panels.open(null, origin = origin, width = 620.dp) { PanelScroll { TraktSection(draft, onChange = { update(it) }, profile = me, trakt = trakt) } } }
                }
                row("mdblist") {
                    KeySetting(
                        "MDBList", "MD" to Color(0xFF4C8DF6), "Notas de IMDb, Rotten Tomatoes, Metacritic y Letterboxd en las fichas. Gratis en mdblist.com → Preferences.",
                        draft.mdbListKey, "https://mdblist.com/preferences/", current = { draft.mdbListKey },
                    ) { update(draft.copy(mdbListKey = it)) }
                }
                row("opensubtitles") {
                    KeySetting(
                        "OpenSubtitles.com", "OS" to Color(0xFF3A8DDE), "Muchos más subtítulos al buscar en internet. Gratis en opensubtitles.com → API consumers.",
                        draft.openSubtitlesKey, "https://www.opensubtitles.com/es/consumers", current = { draft.openSubtitlesKey },
                    ) { update(draft.copy(openSubtitlesKey = it)) }
                }
                row("addons") {
                    val count = remember(draft.addons) { StremioAddons.parse(draft.addons).size }
                    OpenSetting(
                        "Addons de Stremio", "Cualquier addon de Stremio (AIOStreams, Comet, MediaFusion…). Pega la URL de su manifiesto.",
                        value = when (count) { 0 -> "Ninguno"; 1 -> "1 addon"; else -> "$count addons" }, dot = if (count > 0) Green else null, logo = "+" to Color(0xFF8E5CF7),
                    ) { origin -> panels.open(null, origin = origin, width = 620.dp) { PanelScroll { AddonsSection(draft.addons, repository) { update(draft.copy(addons = it)) } } } }
                }
            }
            SettingsTab.SOURCES -> {
                group("Qué se reproduce")
                row("priority") {
                    ChoiceSetting(
                        "Al pulsar Reproducir", "Qué manda al elegir la fuente (y al saltar a otra si falla). Es la primera de la lista de Fuentes.",
                        listOf(Choice("Castellano, luego calidad"), Choice("Calidad, luego castellano"), Choice("Solo castellano")),
                        if (draft.spanishOnly) 2 else if (draft.spanishFirst) 0 else 1,
                    ) { update(draft.copy(spanishOnly = it == 2, spanishFirst = it != 1)) }
                }
                row("switch") {
                    SwitchSetting(
                        "Cambiar de fuente si la elegida falla",
                        "Si eliges una fuente a mano y no funciona, salta sola a la siguiente. Desactivado: te avisa para que elijas otra. «Reproducir» siempre salta sola.",
                        !draft.keepChosenSource,
                    ) { update(draft.copy(keepChosenSource = !it)) }
                }
                row("same") {
                    SwitchSetting("La misma fuente en toda la serie", "El siguiente capítulo empieza con la misma versión que el anterior, si está lista.", draft.sameSource) { update(draft.copy(sameSource = it)) }
                }
                group("Buscadores de fuentes")
                SourceProvider.entries.filter { it != SourceProvider.AIOSTREAMS }.forEach { p ->
                    row("finder:${p.name}") {
                        SwitchSetting(providerName(p), providerHint(p), p.name !in draft.disabledProviders && !draft.addonsOnly) { on ->
                            if (!draft.addonsOnly) update(draft.copy(disabledProviders = if (on) draft.disabledProviders - p.name else draft.disabledProviders + p.name))
                        }
                    }
                }
                row("addons_only") {
                    SwitchSetting("Solo addons de Stremio", "Busca fuentes únicamente en tus addons, sin Torrentio ni buscadores.", draft.addonsOnly) { update(draft.copy(addonsOnly = it)) }
                }
                group("Filtros")
                val note = "Las fuentes que no pasen el filtro se ocultan y no se ponen solas."
                row("filter_quality") { FilterSetting("Calidad", note, Quality.entries, { it.label }, { draft.excludedQualities }) { update(draft.copy(excludedQualities = it)) } }
                row("filter_hdr") { FilterSetting("Características de vídeo", note, HdrType.entries.filter { it != HdrType.SDR }, { it.label }, { draft.excludedHdr }) { update(draft.copy(excludedHdr = it)) } }
                row("filter_audio") {
                    FilterSetting("Códecs de audio", "$note Las que no dicen qué audio llevan siguen a la vista.", AudioCodec.entries, { it.label }, { draft.excludedAudio }) { update(draft.copy(excludedAudio = it)) }
                }
                val broken = BrokenSources.default
                if (broken.titles.isNotEmpty()) row("broken") {
                    OpenSetting("Fuentes rotas", "Las que has descartado con clic derecho. Desde aquí se vuelven a ofrecer.", value = "${broken.titles.size}") { origin ->
                        panels.open(null, origin = origin, width = 620.dp) { PanelScroll { BrokenSourcesSection(broken) } }
                    }
                }
            }
            SettingsTab.LOOK -> {
                row("skin") {
                    ChoiceSetting(
                        "Tema de la app", "Se ve al momento en toda la app. Clásico es el diseño de antes, con carátulas verticales. El color de acento sigue siendo el de tu perfil.",
                        AppSkin.entries.map { skin -> Choice(Skins.label(skin), sample = { SkinSample(skin) }) }, AppSkin.entries.indexOf(draft.appSkin), keepOpen = true,
                    ) { update(draft.copy(skin = AppSkin.entries[it].name)) }
                }
                row("language") {
                    val current = AppLanguage.entries.firstOrNull { it.name == draft.language } ?: AppLanguage.default()
                    ChoiceSetting(
                        "Idioma del contenido", "Títulos, sinopsis y audio preferido. Los menús siguen en español.",
                        AppLanguage.entries.map { Choice(it.label) }, AppLanguage.entries.indexOf(current),
                    ) {
                        update(draft.copy(language = AppLanguage.entries[it].name))
                        com.shieldstream.tv.model.Lang.current = AppLanguage.entries[it]
                        HomeCache.clear()
                    }
                }
                row("cast") { SwitchSetting("Reparto y equipo", "Muestra la fila de actores y directores en las fichas.", draft.showCast) { update(draft.copy(showCast = it)) } }
                row("spoilers") { SwitchSetting("Ocultar spoilers", "Difumina la imagen de los capítulos que aún no has visto.", draft.hideSpoilers) { update(draft.copy(hideSpoilers = it)) } }
                row("screensaver") {
                    val steps = listOf(0, 3, 8, 15, 30)
                    ChoiceSetting(
                        "Salvapantallas de Bambi", "Fondos de películas y series, con la hora, cuando no tocas nada. Nunca durante un vídeo.",
                        steps.map { Choice(if (it == 0) "Desactivado" else "A los $it minutos") }, steps.indexOf(draft.screensaverMinutes).coerceAtLeast(0),
                    ) { update(draft.copy(screensaverMinutes = steps[it])) }
                }
            }
            SettingsTab.HOME -> if (profile != null && profiles != null) {
                fun layout() = me?.homeLayout ?: HomeLayout()
                fun save(next: HomeLayout) { me?.let { profiles.save(it.copy(homeLayout = next)); HomeCache.clear() } }
                val covers = listOf(HomeLayout.AUTO to "Automática", HomeLayout.TOP10 to "Top 10 de hoy", HomeLayout.MYLIST to "De Mi lista", HomeLayout.NONE to "Sin portada")
                row("cover") {
                    ChoiceSetting("Portada", "La imagen grande de arriba. En automática salen las tendencias.", covers.map { Choice(it.second) }, covers.indexOfFirst { it.first == layout().billboard }) {
                        save(layout().copy(billboard = covers[it].first))
                    }
                }
                row("rows") {
                    OpenSetting("Filas del Inicio", "Enciende, apaga y ordena las filas de este perfil. Las listas nuevas (y las de Trakt) se añaden al final.") { origin ->
                        panels.open("Filas del Inicio", "Las flechas suben o bajan cada fila.", origin, 560.dp) { HomeRowsPanel(layout(), profiles.library(me ?: profile).lists) { save(it) } }
                    }
                }
                row("categories") {
                    val all = com.shieldstream.tv.model.Category.entries.filter { !profile.kids || it in com.shieldstream.tv.model.Category.KIDS_SAFE }
                    val hidden = me?.hiddenCategories.orEmpty()
                    OpenSetting("Categorías del Inicio", "Las que se ofrecen en los botones de Inicio.", value = "${all.count { it.name !in hidden }} de ${all.size}") { origin ->
                        panels.open("Categorías del Inicio", null, origin) {
                            PanelChoices(all.map { Choice(CategorySpecs.title(it)) }, checked = { all[it].name !in me?.hiddenCategories.orEmpty() }) { index ->
                                val name = all[index].name
                                me?.let { p -> profiles.save(p.copy(hiddenCategories = if (name in p.hiddenCategories) p.hiddenCategories - name else p.hiddenCategories + name)) }
                            }
                        }
                    }
                }
                row("infinite") { SwitchSetting("Catálogo infinito", "Las filas siguen cargando títulos al llegar al final.", draft.endless) { update(draft.copy(endless = it)) } }
                row("released") {
                    SwitchSetting("Solo lo que ya se puede ver", "Quita del Inicio las películas que aún no han salido en digital en España. La búsqueda las sigue enseñando.", draft.hideUnreleased) {
                        update(draft.copy(hideUnreleased = it))
                        HomeCache.clear()
                    }
                }
            }
            SettingsTab.PLAYBACK -> {
                row("frame_rate") { SwitchSetting("Igualar frecuencia de imagen", "Reduce los tirones en películas a 24 imágenes por segundo, al ritmo de tu pantalla.", draft.matchRefresh) { update(draft.copy(matchRefresh = it)) } }
                row("thumbnails") { SwitchSetting("Miniaturas en la barra de tiempo", "El fotograma de cada momento al pasar el ratón por la barra. Abre el vídeo una segunda vez.", draft.thumbnails) { update(draft.copy(thumbnails = it)) } }
                row("rewind") {
                    val steps = listOf(0, 5, 10, 20)
                    ChoiceSetting("Retroceder al reanudar", "Al seguir algo a medias, empieza unos segundos antes para pillar el hilo.", steps.map { Choice(if (it == 0) "No" else "$it segundos") }, steps.indexOf(draft.resumeRewind).coerceAtLeast(0)) {
                        update(draft.copy(resumeRewind = steps[it]))
                    }
                }
                row("auto_next") { SwitchSetting("Siguiente episodio automático", "En los créditos sale «Siguiente episodio» y, al terminar, empieza solo.", draft.autoNext) { update(draft.copy(autoNext = it)) } }
                row("pause_info") { SwitchSetting("Sinopsis al pausar", "Al pausar salen el logo y la sinopsis de lo que estás viendo.", draft.pauseInfo) { update(draft.copy(pauseInfo = it)) } }
                row("rating") { SwitchSetting("Pedir la nota al terminar", "Al acabar una película o una serie, una tarjeta para puntuarla en Trakt.", draft.askRating) { update(draft.copy(askRating = it)) } }
                row("external") {
                    val installed = remember { ExternalPlayer.installed() }
                    val custom = draft.externalPlayer.takeIf { it.isNotBlank() && installed.none { p -> p.second == it } }
                    ChoiceSetting(
                        "Reproducir en otra app", "Bambi busca la fuente y la abre en el reproductor que elijas. Ahí no hay salto de intro, siguiente episodio ni progreso de Bambi.",
                        listOf(Choice("No")) + installed.map { Choice(it.first) } + Choice("Otro programa…", custom), if (custom != null) installed.size + 1 else installed.indexOfFirst { it.second == draft.externalPlayer } + 1,
                        value = when { draft.externalPlayer.isBlank() -> "No"; custom != null -> java.io.File(custom).nameWithoutExtension; else -> installed.first { it.second == draft.externalPlayer }.first },
                        keepOpen = true,
                    ) { index ->
                        if (index <= installed.size) { update(draft.copy(externalPlayer = installed.getOrNull(index - 1)?.second.orEmpty())); panels.close() }
                        else panels.open("Otro programa", "La ruta de su .exe, por ejemplo C:\\Program Files\\MPV\\mpv.exe") { TextPanel(draft.externalPlayer, "Ruta del programa") { update(draft.copy(externalPlayer = it.trim('"'))); panels.close() } }
                    }
                }
                row("mpv") {
                    val found = mpvFound
                    OpenSetting(
                        "Motor de vídeo (mpv)", if (found == null) "No se encuentra: vuelve a instalar Bambi o pon la ruta de mpv.exe." else "Bambi ya lleva el suyo. Solo hace falta tocarlo si quieres usar otro.",
                        value = if (found == null) "No se encuentra" else if (draft.mpvPath.isBlank() || draft.mpvPath == "mpv") "El de Bambi" else "Otro", dot = if (found == null) Red else null,
                    ) { origin -> panels.open("Motor de vídeo (mpv)", "Vacío, el que lleva Bambi.", origin) { TextPanel(draft.mpvPath.takeIf { it != "mpv" }.orEmpty(), "Ruta de mpv.exe") { update(draft.copy(mpvPath = it.trim('"').ifBlank { "mpv" })); panels.close() } } }
                }
            }
            SettingsTab.AUDIO -> {
                row("equalizer") {
                    ChoiceSetting(
                        "Ecualizador", "Ajusta graves y agudos del reproductor. Voces claras y Noche ayudan con los diálogos. También en el vídeo, con la tecla O.",
                        listOf("Apagado", "Voces claras", "Noche (menos explosiones)", "Más graves", "Más agudos").map { Choice(it) }, EqualizerPreset.entries.indexOf(draft.equalizerPreset),
                    ) { update(draft.copy(equalizer = EqualizerPreset.entries[it].name)) }
                }
                row("audio_delay") {
                    StepSetting("Retardo del audio", "Si las voces van antes que los labios, súbelo. También en el vídeo, con la tecla O.", if (draft.audioDelayMs == 0) "0 ms" else "%+d ms".format(draft.audioDelayMs)) { step ->
                        update(draft.copy(audioDelayMs = (draft.audioDelayMs + step * 25).coerceIn(-1000, 1000)))
                    }
                }
                row("auto_subs") {
                    SwitchSetting("Poner subtítulos en español solos", "Si el audio no está en español y el vídeo no los trae, Bambi los busca en internet y los pone.", draft.autoSubtitles) { update(draft.copy(autoSubtitles = it)) }
                }
                row("sub_size") {
                    val sizes = listOf(80 to "Pequeños", 100 to "Normales", 125 to "Grandes", 150 to "Enormes")
                    ChoiceSetting(
                        "Tamaño de los subtítulos", "El color, el fondo, la letra y la posición se cambian en el vídeo: tecla C → «Editar subtítulos».",
                        sizes.map { Choice(it.second) }, sizes.indexOfFirst { it.first == draft.subtitleStyle.size }, value = sizes.firstOrNull { it.first == draft.subtitleStyle.size }?.second ?: "${draft.subtitleStyle.size} %",
                    ) { update(draft.copy(subtitleStyle = draft.subtitleStyle.copy(size = sizes[it].first))) }
                }
                row("sub_bars") { SwitchSetting("Subtítulos en las franjas negras", "En películas con franjas, bajan a ellas y no tapan la imagen.", draft.subtitlesOnBars) { update(draft.copy(subtitlesOnBars = it)) } }
            }
            SettingsTab.DOWNLOADS -> {
                row("storage") {
                    val folder = downloads?.folder?.path ?: draft.downloadDir.ifBlank { "Vídeos\\Bambi" }
                    OpenSetting("Carpeta de las descargas", "Dónde se guarda lo que bajas para ver sin conexión.\n$folder", value = java.io.File(folder).name) { origin ->
                        panels.open("Carpeta de las descargas", "Vacía, la carpeta Bambi dentro de Vídeos.", origin) {
                            TextPanel(draft.downloadDir, "Por ejemplo, D:\\Películas") { update(draft.copy(downloadDir = it.trim('"'))); panels.close() }
                            if (downloads != null) {
                                Spacer(Modifier.height(14.dp))
                                GhostButton("Abrir la carpeta") { downloads.folder.let { f -> f.mkdirs(); runCatching { java.awt.Desktop.getDesktop().open(f) } } }
                            }
                        }
                    }
                }
                if (requests != null && profiles != null && profile?.kids != true) row("requests") {
                    val pending = requests.pending.size
                    OpenSetting("Peticiones familiares", "Lo que han pedido los perfiles infantiles. Al aprobarlo, aparece en su Mi lista.", value = if (pending == 0) "Ninguna" else if (pending == 1) "1 pendiente" else "$pending pendientes", dot = if (pending > 0) Amber else null) { origin ->
                        panels.open(null, origin = origin, width = 620.dp) { PanelScroll { RequestsSection(requests, profiles) } }
                    }
                }
            }
            SettingsTab.NEARBY -> {
                row("nearby") {
                    SwitchSetting(
                        "Seguir en otra tele",
                        "Pasa lo que ves a otra tele de casa con Bambi, o recíbelo aquí. Con las mismas claves, por tu red y cifrado. En el vídeo: tecla O → «Pasar a otra tele». La primera vez, Windows puede pedir permiso de red: acéptalo.",
                        draft.nearby,
                    ) { update(draft.copy(nearby = it)) }
                }
                row("name") {
                    val own = System.getenv("COMPUTERNAME") ?: "PC"
                    OpenSetting("Nombre de este PC", "Con él lo ven las teles de casa al pasar lo que estás viendo.", value = draft.deviceName.ifBlank { own }) { origin ->
                        panels.open("Nombre de este PC", "Vacío, el de Windows: $own.", origin) { TextPanel(draft.deviceName, own) { update(draft.copy(deviceName = it.take(40))); panels.close() } }
                    }
                }
            }
            SettingsTab.ABOUT -> {
                row("update") {
                    OpenSetting("Actualizaciones", "Bambi mira cada 6 horas si hay otra versión en GitHub.", value = update?.let { "Hay una nueva: ${it.version}" } ?: "Versión ${Updater.VERSION}", dot = update?.let { Green }) { origin ->
                        panels.open(null, origin = origin) { UpdatesSection(update) { kotlin.system.exitProcess(0) } }
                    }
                }
                row("backup") {
                    OpenSetting("Copia de seguridad", "Perfiles, listas, lo visto y los ajustes en un archivo, para llevarlos a otro PC. Las claves no van dentro.") { origin ->
                        panels.open("Copia de seguridad", "Las claves no van dentro.", origin) { BackupPanel() }
                    }
                }
                row("cache") {
                    var cleaned by remember { mutableStateOf(false) }
                    OpenSetting("Liberar caché", "Borra las imágenes, los logos y el Inicio guardados. No toca ajustes, perfiles ni progreso.", value = if (cleaned) "Liberada" else null, dot = if (cleaned) Green else null, chevron = !cleaned) {
                        HomeCache.clear()
                        TitleFactsStore.clear()
                        ImageCache.clear()
                        cleaned = true
                    }
                }
                row("setup") { OpenSetting("Guía de configuración", "Repite paso a paso la configuración del primer arranque.") { onSetup() } }
                row("about") {
                    OpenSetting("Bambi", "Catálogo de TMDB · fuentes de Torrentio · vídeo con mpv.\nTus ajustes están en ${ConfigStore.defaultFile().parentFile}. Las claves van cifradas con tu usuario de Windows.", value = "Versión ${Updater.VERSION}", chevron = false) {}
                }
            }
        }
    }.list

    CompositionLocalProvider(LocalHelp provides help, LocalSidePanels provides panels) {
        Box(Modifier.fillMaxSize().background(ScreenGradient)) {
            CompositionLocalProvider(LocalCovered provides (panels.current != null)) {
                Row(Modifier.fillMaxSize().padding(start = 64.dp, end = 64.dp, top = 30.dp)) {
                    val menu = remember { SettingsTab.entries.associateWith { FocusRequester() } }
                    LaunchedEffect(Unit) { delay(50); runCatching { menu[tab]?.requestFocus() } }
                    Column(Modifier.width(290.dp).fillMaxHeight()) {
                        BackLink(onDone)
                        PaneTitle("Ajustes")
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            tabs.forEach { t -> SideMenuItem(t.label, selected = t == tab, requester = menu.getValue(t)) { if (t != tab) { tab = t; help.text = "" } } }
                        }
                    }
                    Spacer(Modifier.width(44.dp))
                    Column(Modifier.weight(1f).widthIn(max = 1080.dp).fillMaxHeight()) {
                        Spacer(Modifier.height(BackHeight))
                        PaneTitle(tab.label)
                        key(tab) {
                            val state = rememberLazyListState()
                            LazyColumn(Modifier.weight(1f).fadeEdges(state), state = state, verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
                                itemsIndexed(entries, key = { _, it -> it.key }) { index, entry ->
                                    val row = entry.row
                                    if (row == null) Text(
                                        entry.key, color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = 22.dp, top = if (index == 0) 0.dp else 20.dp, bottom = 5.dp),
                                    ) else row()
                                }
                            }
                        }
                        Text(
                            saveError ?: help.text, color = if (saveError != null) Red else Color.White.copy(alpha = 0.72f), fontSize = 16.sp, lineHeight = 22.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.height(118.dp).padding(start = 22.dp, end = 22.dp, top = 10.dp),
                        )
                    }
                }
            }
            SidePanelHost(panels)
        }
    }
}

private val BackHeight = 42.dp

@Composable
private fun PaneTitle(text: String) =
    Text(text, color = Color.White, fontSize = 32.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 20.dp, bottom = 18.dp))

/** En la tele se vuelve con Atrás; con el ratón hace falta un sitio donde pulsar. */
@Composable
private fun BackLink(onBack: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(Modifier.height(BackHeight)) {
        Text(
            "←  Volver", color = Color.White.copy(alpha = if (hovered) 1f else 0.6f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 8.dp).clip(BambiShapes.Pill).hoverable(interaction)
                .clickable(interactionSource = interaction, indication = null, enabled = !LocalCovered.current, onClick = onBack).padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

// -------------------------------------------------------------------------------------------------------------------
// Filas
// -------------------------------------------------------------------------------------------------------------------

@Composable
private fun SettingRow(title: String, help: String, onClick: (FocusRequester) -> Unit, logo: Pair<String, Color>? = null, trailing: @Composable RowScope.(ink: Color, hot: Boolean) -> Unit) {
    val pane = LocalHelp.current
    val requester = remember { FocusRequester() }
    var hot by remember { mutableStateOf(false) }
    // La explicación puede cambiar con la fila señalada (al tocar el propio ajuste).
    val text by rememberUpdatedState(help)
    FocusRow(onClick = { onClick(requester) }, requester = requester) { ink, isHot ->
        LaunchedEffect(isHot, text) { hot = isHot; if (isHot) pane.text = text }
        logo?.let { ServiceLogo(it); Spacer(Modifier.width(16.dp)) }
        Text(title, color = ink, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(22.dp))
        trailing(ink, isHot)
    }
}

@Composable
private fun SwitchSetting(title: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingRow(title, help, onClick = { onChange(!checked) }) { _, hot -> TvSwitch(checked, onLight = hot) }

/** Algo que se abre: un panel o una acción. [value] sale a la derecha y [dot], delante, dice cómo está. */
@Composable
private fun OpenSetting(title: String, help: String, value: String? = null, dot: Color? = null, logo: Pair<String, Color>? = null, chevron: Boolean = true, onClick: (FocusRequester) -> Unit) =
    SettingRow(title, help, onClick = onClick, logo = logo) { ink, _ ->
        if (dot != null) {
            Box(Modifier.size(9.dp).background(dot, CircleShape))
            Spacer(Modifier.width(9.dp))
        }
        value?.let {
            Text(it, color = ink.copy(alpha = 0.68f), fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 340.dp))
        }
        if (chevron) {
            Spacer(Modifier.width(8.dp))
            Text("›", color = ink.copy(alpha = 0.68f), fontSize = 26.sp, lineHeight = 26.sp)
        }
    }

/** Una de varias: abre el panel de la derecha con todas y la actual marcada. */
@Composable
private fun ChoiceSetting(title: String, help: String, choices: List<Choice>, selected: Int, value: String? = choices.getOrNull(selected)?.label, keepOpen: Boolean = false, onSelect: (Int) -> Unit) {
    val panels = LocalSidePanels.current
    val now by rememberUpdatedState(selected)
    val options by rememberUpdatedState(choices)
    val select by rememberUpdatedState(onSelect)
    OpenSetting(title, help, value) { origin ->
        panels.open(title, help, origin) {
            PanelChoices(options, now) {
                if (it != now || keepOpen) select(it)
                if (!keepOpen) panels.close()
            }
        }
    }
}

/** Un valor que sube y baja a saltos, sin salir de la fila. */
@Composable
private fun StepSetting(title: String, help: String, value: String, onStep: (Int) -> Unit) =
    SettingRow(title, help, onClick = { onStep(1) }) { ink, _ ->
        @Composable
        fun button(label: String, step: Int) = Box(
            Modifier.size(32.dp).clip(CircleShape).border(1.dp, ink.copy(alpha = 0.35f), CircleShape).clickable(enabled = !LocalCovered.current) { onStep(step) },
            contentAlignment = Alignment.Center,
        ) { Text(label, color = ink, fontSize = 18.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold) }
        button("−", -1)
        Text(value, color = ink.copy(alpha = 0.8f), fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(92.dp))
        button("+", 1)
    }

/** Fuentes que no se quieren ver: en el panel, encendidas las que sí. */
@Composable
private fun <T : Enum<T>> FilterSetting(title: String, help: String, values: List<T>, label: (T) -> String, excluded: () -> Set<String>, onChange: (Set<String>) -> Unit) {
    val panels = LocalSidePanels.current
    val shown = values.count { it.name !in excluded() }
    OpenSetting(title, help, value = if (shown == values.size) "Todos" else if (shown == 0) "Ninguno" else "$shown de ${values.size}") { origin ->
        panels.open(title, help, origin) {
            PanelChoices(values.map { Choice(label(it)) }, checked = { values[it].name !in excluded() }) { index ->
                val name = values[index].name
                onChange(if (name in excluded()) excluded() - name else excluded() + name)
            }
        }
    }
}

private fun logoOf(service: DebridService): Pair<String, Color> = when (service) {
    DebridService.REAL_DEBRID -> "RD" to Color(0xFF6DB33F)
    DebridService.TORBOX -> "TB" to Color(0xFF7C5CFF)
    DebridService.PREMIUMIZE -> "PM" to Color(0xFFE5533D)
    DebridService.ALLDEBRID -> "AD" to Color(0xFFE9A21B)
    DebridService.DEBRID_LINK -> "DL" to Color(0xFF2F7DE1)
    DebridService.OFFCLOUD -> "OC" to Color(0xFF1FA58E)
}

@Composable
private fun ServiceLogo(logo: Pair<String, Color>) {
    Box(Modifier.size(34.dp).background(logo.second, CircleShape), contentAlignment = Alignment.Center) {
        if (logo.first == "+") Icon(AppIcons.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        else Text(logo.first, fontFamily = BambiFonts.display, fontSize = 16.sp, color = Color.White)
    }
}

/** Cuenta o clave de un servicio: a la derecha cómo está; al pulsarla, el panel para cambiarla. */
@Composable
private fun KeySetting(
    title: String,
    logo: Pair<String, Color>,
    about: String,
    value: String,
    link: String,
    required: Boolean = false,
    /** Resultado de probarla; nulo si no se comprueba. */
    status: (() -> KeyStatus?)? = null,
    checking: () -> Boolean = { false },
    extra: (@Composable () -> Unit)? = null,
    current: () -> String,
    onSave: (String) -> Unit,
) {
    val panels = LocalSidePanels.current
    fun state(key: String): Pair<Color?, String> {
        val result = status?.invoke()
        return when {
            key.isBlank() -> (if (required) Amber else null) to "Sin configurar"
            status == null -> Green to "Configurado"
            result == null -> null to if (checking()) "Comprobando…" else "Sin comprobar"
            result.ok -> Green to "Conectado"
            else -> Red to "No funciona"
        }
    }
    val (dot, label) = state(value)
    val problem = status?.invoke()?.takeIf { value.isNotBlank() }?.message
    val help = listOfNotNull(problem, about, value.takeIf { it.isNotBlank() }?.let { "Clave: •••• ${it.takeLast(4)}" }).joinToString("\n")
    val save by rememberUpdatedState(onSave)
    OpenSetting(title, help, value = label, dot = dot, logo = logo) { origin ->
        panels.open(title, about, origin, 520.dp) {
            val (color, text) = state(current())
            Row(verticalAlignment = Alignment.CenterVertically) {
                color?.let { Box(Modifier.size(9.dp).background(it, CircleShape)); Spacer(Modifier.width(9.dp)) }
                Text(text + current().takeIf { it.isNotBlank() }?.let { "  ·  •••• ${it.takeLast(4)}" }.orEmpty(), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            status?.invoke()?.takeIf { !it.ok && current().isNotBlank() }?.let { Text(it.message, color = Red, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(18.dp))
            // Al guardar, el campo se vacía y arriba se ve si la clave vale.
            key(current()) { TextPanel("", if (current().isBlank()) "Pega aquí la clave" else "Clave nueva", save = if (status != null) "Comprobar y guardar" else "Guardar", needed = true) { save(it) } }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("Dónde sacar la clave  ↗") { openInBrowser(link) }
                if (current().isNotBlank()) GhostButton("Quitar clave") { save("") }
            }
            extra?.let { Spacer(Modifier.height(24.dp)); it() }
        }
    }
}

// -------------------------------------------------------------------------------------------------------------------
// Paneles
// -------------------------------------------------------------------------------------------------------------------

/** Para el contenido largo que no es una lista de opciones. */
@Composable
private fun ColumnScope.PanelScroll(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)

/** Un campo de texto con «Pegar» y «Guardar» (o Intro). [needed]: vacío no se guarda. */
@Composable
private fun TextPanel(initial: String, placeholder: String, save: String = "Guardar", needed: Boolean = false, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    LaunchedEffect(Unit) { delay(180); runCatching { focus.requestFocus() } }
    fun done() { if (!needed || text.isNotBlank()) onSave(text.trim()) }
    BasicTextField(
        value = text,
        onValueChange = { text = it.replace("\n", "") },
        singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 17.sp, fontFamily = FontFamily.Monospace),
        cursorBrush = SolidColor(Color.White),
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { done(); true } else false
        },
        decorationBox = { field ->
            Box(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .border(if (focused) 2.dp else 1.dp, Color.White.copy(alpha = if (focused) 1f else 0.2f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                if (text.isEmpty()) Text(placeholder, color = Color.White.copy(alpha = 0.35f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
        },
    )
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GhostButton(save, primary = true) { done() }
        GhostButton("Pegar") { clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { text = it.replace("\n", "") } }
    }
}

/** Las filas del Inicio: encenderlas, apagarlas y ordenarlas. */
@Composable
private fun ColumnScope.HomeRowsPanel(layout: HomeLayout, lists: List<CustomList>, onSave: (HomeLayout) -> Unit) {
    val available = HomeLayout.available(HomeLayout.CATALOG_ROWS_ALL, lists)
    val all = layout.all(available)
    val state = rememberLazyListState()
    LazyColumn(Modifier.weight(1f).fadeEdges(state), state = state, verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(all, key = { _, id -> id }) { index, id ->
            val on = id !in layout.hidden
            FocusRow(onClick = { onSave(layout.toggle(id)) }, modifier = Modifier.animateItem()) { ink, hot ->
                Text(HomeLayout.label(id, lists), color = ink.copy(alpha = if (on) 1f else 0.5f), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                @Composable
                fun arrow(label: String, enabled: Boolean, step: Int) = Box(
                    Modifier.size(34.dp).clip(CircleShape).clickable(enabled = enabled) { onSave(layout.move(id, step, available)) }, contentAlignment = Alignment.Center,
                ) { Text(label, color = ink.copy(alpha = if (enabled) 0.8f else 0.2f), fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                arrow("↑", index > 0, -1)
                arrow("↓", index < all.lastIndex, 1)
                Spacer(Modifier.width(10.dp))
                TvSwitch(on, onLight = hot)
            }
        }
    }
    Box(Modifier.padding(top = 10.dp, bottom = 28.dp)) { GhostButton("Como al principio", enabled = layout != HomeLayout()) { onSave(HomeLayout()) } }
}

@Composable
private fun BackupPanel() {
    var message by remember { mutableStateOf<String?>(null) }
    var restored by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        PanelAction("Guardar una copia", "En un archivo, donde quieras") {
            Backup.chooseSave()?.let { file -> message = runCatching { Backup.write(file); "Guardada en $file" }.getOrElse { "No se ha podido guardar (${it.message})." } }
        }
        PanelAction("Recuperar una copia", "Sustituye lo que hay ahora en este PC") {
            Backup.chooseOpen()?.let { file ->
                runCatching { Backup.read(file) }
                    .onSuccess { restored = true; message = "Recuperada. Cierra Bambi y vuelve a abrirlo para verla." }
                    .onFailure { message = it.message ?: "No se ha podido leer ese archivo." }
            }
        }
        message?.let { Text(it, color = Color.White.copy(alpha = 0.72f), fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 10.dp)) }
        // Sin guardar nada más: lo recuperado es lo que tiene que quedar.
        if (restored) Box(Modifier.padding(top = 10.dp)) { GhostButton("Cerrar Bambi", primary = true) { Runtime.getRuntime().halt(0) } }
    }
}

@Composable
private fun PanelAction(label: String, note: String, onClick: () -> Unit) = FocusRow(onClick = onClick) { ink, _ ->
    Column(Modifier.weight(1f)) {
        Text(label, color = ink, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(note, color = ink.copy(alpha = 0.62f), fontSize = 14.sp, lineHeight = 18.sp)
    }
}

/** Muestra de un tema: su fondo, su botón y sus carátulas. */
@Composable
private fun SkinSample(skin: AppSkin) {
    val t = Skins.of(skin)
    val frame = RoundedCornerShape(9.dp)
    val image = RoundedCornerShape(if (t.floatingBar) 8.dp else 3.dp)
    Column(Modifier.size(width = 124.dp, height = 74.dp).background(t.background, frame).border(1.dp, Color.White.copy(alpha = 0.18f), frame).padding(10.dp)) {
        Box(Modifier.size(width = 40.dp, height = 11.dp).background(BambiColors.Accent, if (t.floatingBar) CircleShape else RoundedCornerShape(3.dp)))
        if (t.classic) {
            Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(4) { Box(Modifier.size(width = 21.dp, height = 32.dp).background(t.surfaceHigh, image).border(1.dp, t.stroke, image)) }
            }
            return@Column
        }
        repeat(2) { line ->
            Spacer(Modifier.height(if (line == 0) 7.dp else 5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { Box(Modifier.size(width = 30.dp, height = 15.dp).background(t.surfaceHigh, image).border(1.dp, t.stroke, image)) }
            }
        }
    }
}

private fun providerName(p: SourceProvider): String = when (p) {
    SourceProvider.CASTELLANO -> "Castellano"
    SourceProvider.TORRENTIO -> "Torrentio"
    SourceProvider.PEERFLIX -> "Peerflix"
    SourceProvider.KNABEN -> "Knaben"
    SourceProvider.THEPIRATEBAY -> "The Pirate Bay"
    SourceProvider.NYAA -> "Nyaa"
    SourceProvider.COMET -> "Comet"
    SourceProvider.AIOSTREAMS -> "AIOStreams"
}

private fun providerHint(p: SourceProvider): String = when (p) {
    SourceProvider.CASTELLANO -> "El buscador propio de Bambi en webs españolas."
    SourceProvider.TORRENTIO -> "El más completo; también dice qué está en caché."
    SourceProvider.PEERFLIX -> "Más fuentes en español."
    SourceProvider.KNABEN, SourceProvider.THEPIRATEBAY -> "Buscador propio de Bambi."
    SourceProvider.NYAA -> "Anime."
    SourceProvider.COMET -> "Otro buscador, con tu clave de debrid."
    SourceProvider.AIOSTREAMS -> ""
}

// -------------------------------------------------------------------------------------------------------------------
// Piezas que usan también otras pantallas
// -------------------------------------------------------------------------------------------------------------------

@Composable
fun BambiSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = BambiColors.Accent,
            checkedBorderColor = BambiColors.Accent,
            uncheckedThumbColor = Color.White.copy(alpha = 0.7f),
            uncheckedTrackColor = BambiColors.SurfaceHigh,
            uncheckedBorderColor = Color.White.copy(alpha = 0.18f),
        ),
    )
}

/** Botón discreto (o blanco, si es el principal), con el mismo aire que los de la ficha. */
@Composable
fun GhostButton(label: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier.clip(BambiShapes.Pill)
            .background(
                when {
                    primary -> if (hovered) Color.White.copy(alpha = 0.85f) else Color.White
                    hovered && enabled -> BambiColors.SurfaceHigh
                    else -> BambiColors.Glass.copy(alpha = 0.06f)
                },
            )
            .border(1.dp, if (primary) Color.Transparent else Color.White.copy(alpha = 0.2f), BambiShapes.Pill)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            color = if (primary) Color.Black else Color.White.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Botón que abre una web en el navegador del PC. */
@Composable
fun LinkButton(label: String, url: String) {
    androidx.compose.material3.TextButton(onClick = { openInBrowser(url) }) { Text("$label ↗", color = BambiColors.Text.copy(alpha = 0.7f), fontSize = 13.sp) }
}

@Composable
internal fun Section(title: String, hint: String) {
    if (LocalInPanel.current) return PanelTitle(title, hint)
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(hint, color = BambiColors.Muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
internal fun StatusLine(status: KeyStatus) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.size(9.dp).background(if (status.ok) BambiColors.Cached else BambiColors.Accent, CircleShape))
        Text(status.message, color = BambiColors.Text, fontSize = 14.sp)
    }
}

/** Solo para la prueba con datos reales: abrir Ajustes en una sección. */
object SettingsTourHook {
    @Volatile
    var tab: SettingsTab? = null
}
