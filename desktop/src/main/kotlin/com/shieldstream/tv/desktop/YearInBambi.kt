package com.shieldstream.tv.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.DayMoment
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.YearGenre
import com.shieldstream.tv.model.YearPerson
import com.shieldstream.tv.model.YearPlay
import com.shieldstream.tv.model.YearReview
import com.shieldstream.tv.model.YearStats
import com.shieldstream.tv.model.YearTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale

/** «Tu año en Bambi»: con Trakt, de su historial; sin él, de lo que se ha terminado en este PC. */
object YearInBambi {
    /** De qué año toca: en diciembre, el que acaba; en enero, el que acabó; si no, ninguno. */
    fun current(): Int? = YearReview.yearFor(Calendar.getInstance())

    private val cache = HashMap<String, YearReview>()

    suspend fun load(year: Int, profile: DesktopProfile, library: LibraryStore, repository: DesktopRepository, trakt: TraktManager?): YearReview? {
        val key = "${profile.id}:$year"
        synchronized(cache) { cache[key] }?.let { return it }
        val zone = ZoneId.systemDefault()
        val from = LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val plays = runCatching { trakt?.history(from, to) }.getOrNull() ?: localPlays(library, from, to)
        val stats = YearStats.of(year, plays) ?: return null
        val gate = Semaphore(6)
        // Con los que más tiempo han ocupado sale lo mismo que con todos, y son muchas menos peticiones.
        val details = coroutineScope {
            stats.titles.take(60).map { time ->
                async {
                    gate.withPermit {
                        val type = if (time.key.startsWith("tv:")) MediaType.TV else MediaType.MOVIE
                        runCatching { repository.yearDetail(type, time.key.substringAfter(':')) }.getOrNull()?.let { Entry(time, it) }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        return summarize(stats, details).also { synchronized(cache) { cache[key] = it } }
    }

    internal fun localPlays(library: LibraryStore, from: Long, to: Long): List<YearPlay> = library.progress
        .filter { it.finished && it.updatedAt in from until to && it.durationSec > 300 }
        .mapNotNull { p -> TraktKeys.toTrakt(p.key)?.let { YearPlay(it, p.updatedAt, (p.durationSec / 60).toInt()) } }

    class Entry(val time: YearStats.TitleTime, val detail: YearDetail)

    /** Lo mismo que en la tele (YearReviewRepositoryImpl.summarize). */
    fun summarize(stats: YearStats, details: List<Entry>): YearReview {
        fun Entry.title() = YearTitle(detail.item, detail.logoUrl, time.minutes, time.plays)
        val shows = details.filter { it.detail.item.type == MediaType.TV }
        val movies = details.filter { it.detail.item.type == MediaType.MOVIE }
        // La película del año es la que se ha vuelto a ver; si no hay, la mejor de las vistas.
        val movie = movies.filter { it.time.plays > 1 }.maxByOrNull { it.time.plays } ?: movies.maxByOrNull { it.detail.item.rating ?: 0f }
        val genres = HashMap<String, Int>()
        details.forEach { e ->
            val main = e.detail.genres.take(2)
            main.forEach { genres[it] = (genres[it] ?: 0) + e.time.minutes / main.size }
        }
        val people = details.flatMap { d -> d.detail.cast.filter { it.photoUrl != null }.map { it to d } }.groupBy { it.first.id }.values
        val person = people.filter { it.size > 1 }.maxWithOrNull(compareBy({ it.size }, { list -> list.sumOf { it.second.time.minutes } }))
            ?: people.firstOrNull { it.first().second === details.firstOrNull() }
        return YearReview(
            stats = stats,
            show = shows.firstOrNull()?.title(),
            otherShows = shows.drop(1).take(4).map { it.title() },
            movie = movie?.title(),
            genres = genres.entries.sortedByDescending { it.value }.take(5).map { YearGenre(it.key, it.value) },
            person = person?.let { list -> YearPerson(list.first().first, list.map { it.second.detail.item }.distinctBy { it.key }) },
            posters = details.mapNotNull { it.detail.item.posterUrl },
        )
    }
}

internal enum class YearSlide { COVER, HOURS, COUNTS, SHOW, MOVIE, GENRES, PERSON, WHEN, SUMMARY }

/** Las que tienen algo que contar. */
internal fun slidesOf(review: YearReview): List<YearSlide> = YearSlide.entries.filter { slide ->
    when (slide) {
        YearSlide.SHOW -> review.show != null
        YearSlide.MOVIE -> review.movie != null
        YearSlide.GENRES -> review.genres.size >= 2
        YearSlide.PERSON -> review.person != null
        else -> true
    }
}

@Composable
fun YearScreen(year: Int, profile: DesktopProfile, library: LibraryStore, repository: DesktopRepository, trakt: TraktManager?, onNotice: (String) -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    val state by produceState<Load<YearReview?>>(Load.Loading, year, profile.id, retry) {
        value = Load.Loading
        value = load { YearInBambi.load(year, profile, library, repository, trakt) }
    }
    when (val s = state) {
        Load.Loading -> Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = BambiColors.Accent)
                Spacer(Modifier.height(22.dp))
                Text("Repasando todo lo que has visto…", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        is Load.Failed -> Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No se ha podido preparar el resumen.", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(18.dp))
                PillButton("Volver a intentarlo", null, primary = true) { retry++ }
            }
        }
        is Load.Ok -> s.value?.let { Stories(it, profile, onNotice) }
            ?: Centered { Text("Este año has visto muy poco para hacer un resumen. El que viene, más.", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
    }
}

private const val SLIDE_MS = 9_000f

@Composable
private fun Stories(review: YearReview, profile: DesktopProfile, onNotice: (String) -> Unit) {
    val slides = remember(review) { slidesOf(review) }
    var index by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(index) { progress.snapTo(0f) }
    LaunchedEffect(index, paused) {
        if (paused) return@LaunchedEffect
        if (index == slides.lastIndex) { progress.snapTo(1f); return@LaunchedEffect }
        progress.animateTo(1f, tween((SLIDE_MS * (1f - progress.value)).toInt().coerceAtLeast(1), easing = LinearEasing))
        index++
    }
    fun go(step: Int) { index = (index + step).coerceIn(slides.indices) }
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionRight -> { go(1); true }
                Key.DirectionLeft -> { go(-1); true }
                Key.Spacebar, Key.Enter -> { if (index == slides.lastIndex) index = 0 else paused = !paused; true }
                else -> false
            }
        }.focusRequester(focus).focusable(),
    ) {
        key(index) { Slide(slides[index], review, profile, onNotice) }
        // Clic a la izquierda, la anterior; a la derecha, la siguiente (la última tiene su botón de guardar).
        if (slides[index] != YearSlide.SUMMARY) Row(Modifier.fillMaxSize().padding(top = 100.dp)) {
            Box(Modifier.weight(0.3f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null) { go(-1) })
            Box(Modifier.weight(0.7f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null) { go(1) })
        }
        Row(Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 96.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            slides.indices.forEach { i ->
                Box(Modifier.weight(1f).height(3.dp).clip(BambiShapes.Pill).background(Color.White.copy(alpha = 0.28f)).clickable { index = i }) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(if (i < index) 1f else if (i == index) progress.value else 0f).background(Color.White))
                }
            }
        }
    }
}

/** Entra subiendo un poco y encendiéndose, [order] pasos después que lo primero. */
@Composable
private fun Modifier.enter(order: Int = 0): Modifier {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(520, delayMillis = 90 + order * 150, easing = FastOutSlowInEasing)) }
    return graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * 26.dp.toPx() }
}

@Composable
private fun countUp(target: Int, order: Int = 0): Int {
    val value = remember(target) { Animatable(0f) }
    LaunchedEffect(target) { value.animateTo(1f, tween(1_300, delayMillis = 120 + order * 150, easing = FastOutSlowInEasing)) }
    return Math.round(target * value.value)
}

/** Fondo de color: el del perfil girado [turn] grados, distinto en cada tarjeta, con el año enorme detrás. */
@Composable
private fun ColorSlide(turn: Float, year: Int, modifier: Modifier = Modifier.fillMaxSize(), content: @Composable BoxScope.() -> Unit) {
    val accent = BambiColors.Accent
    val brush = remember(accent, turn) {
        val c = java.awt.Color(accent.toArgb())
        val hsb = java.awt.Color.RGBtoHSB(c.red, c.green, c.blue, null)
        fun tone(shift: Float, s: Float, b: Float) = Color(java.awt.Color.HSBtoRGB(((hsb[0] * 360 + turn + shift + 360f) % 360f) / 360f, s, b))
        Brush.linearGradient(listOf(tone(0f, 0.84f, 0.7f), tone(-20f, 0.88f, 0.36f), tone(-38f, 0.9f, 0.12f)))
    }
    Box(modifier.background(brush)) {
        Text(
            (year % 100).toString().padStart(2, '0'),
            fontFamily = BambiFonts.display, fontSize = 980.sp, lineHeight = 980.sp, color = Color.White.copy(alpha = 0.055f), softWrap = false,
            modifier = Modifier.align(Alignment.CenterEnd).wrapContentHeight(unbounded = true).offset(x = 50.dp, y = 40.dp),
        )
        content()
    }
}

@Composable
private fun Big(text: String, size: TextUnit, modifier: Modifier = Modifier, lines: Int = 1) =
    Text(text.uppercase(), fontFamily = BambiFonts.display, fontSize = size, lineHeight = size * 0.98f, color = Color.White, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
private fun Small(text: String, modifier: Modifier = Modifier, size: TextUnit = 24.sp, alpha: Float = 0.88f) =
    Text(text, color = Color.White.copy(alpha = alpha), fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.SemiBold, modifier = modifier)

private fun plural(n: Int, one: String, many: String) = if (n == 1) one else many

@Composable
private fun Slide(slide: YearSlide, review: YearReview, profile: DesktopProfile, onNotice: (String) -> Unit) {
    val stats = review.stats
    val start = Modifier.padding(start = 96.dp, end = 96.dp)
    when (slide) {
        YearSlide.COVER -> ColorSlide(0f, stats.year) {
            PosterWall(review.posters, Modifier.align(Alignment.CenterEnd))
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.62f to Color.Transparent)))
            Column(Modifier.align(Alignment.CenterStart).then(start)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.enter()) {
                    ProfileAvatar(profile, 56.dp)
                    Spacer(Modifier.width(16.dp))
                    Small(profile.name, size = 28.sp)
                }
                Spacer(Modifier.height(18.dp))
                Big("Tu ${stats.year}", 200.sp, Modifier.enter(1))
                Big("en Bambi", 84.sp, Modifier.enter(2))
                Spacer(Modifier.height(22.dp))
                Small("‹ › pasar  ·  Espacio, parar", Modifier.enter(4), size = 18.sp, alpha = 0.66f)
            }
        }
        YearSlide.HOURS -> ColorSlide(22f, stats.year) {
            val hours = stats.minutes / 60
            Column(Modifier.align(Alignment.CenterStart).then(start)) {
                Small("Has pasado delante de la pantalla", Modifier.enter(), size = 32.sp)
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.enter(1)) {
                    Big(countUp(hours, 1).toString(), 320.sp)
                    Spacer(Modifier.width(22.dp))
                    Big(plural(hours, "hora", "horas"), 110.sp, Modifier.padding(bottom = 44.dp))
                }
                val days = stats.minutes / 1440f
                Small(
                    when {
                        days >= 2f -> "Son " + String.format(Locale.forLanguageTag("es"), if (days >= 10f) "%.0f" else "%.1f", days) + " días enteros, con sus noches."
                        days >= 1f -> "Más de un día entero sin levantarse del sofá."
                        else -> "Poco, pero bien elegido."
                    },
                    Modifier.enter(4), size = 30.sp,
                )
            }
        }
        YearSlide.COUNTS -> ColorSlide(230f, stats.year) {
            Column(Modifier.align(Alignment.CenterStart).then(start)) {
                Row(horizontalArrangement = Arrangement.spacedBy(84.dp)) {
                    listOf(
                        Triple(stats.movies, "película", "películas"), Triple(stats.episodes, "capítulo", "capítulos"), Triple(stats.shows, "serie", "series"),
                    ).forEachIndexed { i, (n, one, many) ->
                        Column(Modifier.enter(i)) {
                            Big(countUp(n, i).toString(), 190.sp)
                            Big(plural(n, one, many), 54.sp)
                        }
                    }
                }
                Spacer(Modifier.height(36.dp))
                Small("Repartido en ${stats.activeDays} ${plural(stats.activeDays, "día", "días")}", Modifier.enter(4), size = 28.sp)
            }
        }
        YearSlide.SHOW -> review.show?.let { show ->
            TitleSlide(show, "Tu serie del año") {
                Small("${show.plays} ${plural(show.plays, "capítulo", "capítulos")} · ${show.minutes / 60} ${plural(show.minutes / 60, "hora", "horas")}", Modifier.enter(3), size = 28.sp)
                if (review.otherShows.isNotEmpty()) Small("También: " + review.otherShows.joinToString(", ") { it.item.title }, Modifier.enter(4).widthIn(max = 760.dp), size = 20.sp, alpha = 0.72f)
            }
        }
        YearSlide.MOVIE -> review.movie?.let { movie ->
            TitleSlide(movie, "Tu película del año") {
                val rating = movie.item.rating?.let { "%.1f".format(it).replace('.', ',') }
                Small(if (movie.plays > 1) "La viste ${movie.plays} veces" else "La mejor valorada de las que viste" + rating?.let { ": $it" }.orEmpty(), Modifier.enter(3), size = 28.sp)
            }
        }
        YearSlide.GENRES -> ColorSlide(150f, stats.year) {
            Column(Modifier.align(Alignment.CenterStart).then(start)) {
                Small("Lo tuyo este año ha sido", Modifier.enter(), size = 32.sp)
                Big(review.genres.first().name, 170.sp, Modifier.enter(1))
                Spacer(Modifier.height(26.dp))
                val top = review.genres.first().minutes.coerceAtLeast(1)
                review.genres.forEachIndexed { i, g ->
                    Row(Modifier.enter(2 + i).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Small(g.name, Modifier.width(240.dp), size = 22.sp)
                        Box(Modifier.height(14.dp).width((520f * g.minutes / top).dp.coerceAtLeast(14.dp)).clip(BambiShapes.Pill).background(Color.White.copy(alpha = if (i == 0) 1f else 0.55f)))
                        Small("  ${g.minutes / 60} h", size = 18.sp, alpha = 0.7f)
                    }
                }
            }
        }
        YearSlide.PERSON -> ColorSlide(300f, stats.year) {
            val person = review.person ?: return@ColorSlide
            Row(Modifier.align(Alignment.CenterStart).then(start), verticalAlignment = Alignment.CenterVertically) {
                RemoteImage(person.person.photoUrl?.replace("/w185/", "/h632/"), Modifier.enter().size(320.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)))
                Spacer(Modifier.width(56.dp))
                Column {
                    Small("No has parado de encontrarte con", Modifier.enter(1), size = 30.sp)
                    Big(person.person.name, 116.sp, Modifier.enter(2), lines = 2)
                    Small("En ${person.titles.size} de las que has visto", Modifier.enter(3), size = 24.sp)
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.enter(4), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        person.titles.take(5).forEach { RemoteImage(it.posterUrl, Modifier.width(104.dp).aspectRatio(2f / 3f).clip(BambiShapes.Poster)) }
                    }
                }
            }
        }
        YearSlide.WHEN -> ColorSlide(190f, stats.year) {
            val names = listOf("Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio", "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre")
            val best = stats.months.indices.maxBy { stats.months[it] }
            Column(Modifier.align(Alignment.CenterStart).then(start)) {
                Small("Tu mes ha sido", Modifier.enter(), size = 32.sp)
                Big(names[best], 170.sp, Modifier.enter(1))
                Spacer(Modifier.height(12.dp))
                val top = stats.months.max().coerceAtLeast(1)
                Row(Modifier.enter(2).height(150.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                    stats.months.forEachIndexed { i, minutes ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.width(38.dp).height((118f * minutes / top).dp.coerceAtLeast(4.dp)).clip(BambiShapes.Badge).background(Color.White.copy(alpha = if (i == best) 1f else 0.4f)))
                            Small(names[i].take(1), size = 15.sp, alpha = 0.75f)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                val day = java.time.Instant.ofEpochMilli(stats.busiestDay).atZone(ZoneId.systemDefault()).toLocalDate()
                Small("Tu día grande: el ${day.dayOfMonth} de ${names[day.monthValue - 1].lowercase()}, ${runtimeLabel(stats.busiestDayMinutes)}", Modifier.enter(3), size = 24.sp)
                if (stats.streakDays > 1) Small("Tu mejor racha: ${stats.streakDays} días seguidos", Modifier.enter(4), size = 24.sp)
                Small(
                    when (stats.moment) {
                        DayMoment.MORNING -> "Eres de ver cosas por la mañana"
                        DayMoment.AFTERNOON -> "Eres de sofá y tarde"
                        DayMoment.EVENING -> "Eres de los de después de cenar"
                        DayMoment.NIGHT -> "Eres de los que se acuestan tarde"
                    },
                    Modifier.enter(5), size = 24.sp,
                )
            }
        }
        YearSlide.SUMMARY -> SummarySlide(review, profile, onNotice)
    }
}

@Composable
private fun TitleSlide(title: YearTitle, label: String, more: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        RemoteImage(title.item.backdropUrl, Modifier.fillMaxSize(), alignment = Alignment.TopCenter)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.88f), 0.6f to Color.Black.copy(alpha = 0.2f), 1f to Color.Transparent)))
        Column(Modifier.align(Alignment.CenterStart).padding(start = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Small(label, Modifier.enter(), size = 32.sp)
            if (title.logoUrl != null) LogoImage(title.logoUrl!!, Modifier.enter(1).height(190.dp).width(660.dp), alignment = Alignment.CenterStart)
            else Big(title.item.title, 130.sp, Modifier.enter(1).widthIn(max = 900.dp), lines = 2)
            more()
        }
    }
}

/** Muro de carátulas inclinado que sube despacio. */
@Composable
private fun PosterWall(posters: List<String>, modifier: Modifier) {
    if (posters.size < 6) return
    val drift = remember { Animatable(0f) }
    LaunchedEffect(Unit) { drift.animateTo(1f, tween(16_000, easing = LinearEasing)) }
    Row(modifier.offset(x = 50.dp).requiredHeight(1500.dp).graphicsLayer { rotationZ = 11f }, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(3) { column ->
            Column(
                Modifier.wrapContentHeight(unbounded = true).graphicsLayer { translationY = ((if (column % 2 == 0) -1f else 1f) * drift.value * 80f + if (column % 2 == 0) 0f else -90f).dp.toPx() },
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                repeat(5) { row -> RemoteImage(posters[(column * 5 + row) % posters.size], Modifier.size(190.dp, 285.dp).clip(BambiShapes.Poster).background(Color.White.copy(alpha = 0.08f))) }
            }
        }
    }
}

/** La tarjeta final: se guarda como imagen en Imágenes. */
@Composable
private fun SummarySlide(review: YearReview, profile: DesktopProfile, onNotice: (String) -> Unit) {
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val stats = review.stats
    Box(Modifier.fillMaxSize()) {
        ColorSlide(0f, stats.year) {}
        Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(64.dp)) {
            Box(Modifier.enter().clip(BambiShapes.Panel).drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }) {
                ColorSlide(12f, stats.year, Modifier.size(440.dp, 620.dp)) {
                    Column(Modifier.fillMaxSize().padding(30.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ProfileAvatar(profile, 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Small(profile.name, size = 18.sp)
                        }
                        Big("Tu ${stats.year}", 84.sp, Modifier.padding(top = 10.dp))
                        Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            review.posters.take(4).forEach { RemoteImage(it, Modifier.weight(1f).aspectRatio(2f / 3f).clip(BambiShapes.Poster)) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                            listOf(stats.minutes / 60 to "horas", stats.movies to "películas", stats.episodes to "capítulos").forEach { (n, label) ->
                                Column { Big("$n", 46.sp); Small(label, size = 13.sp, alpha = 0.75f) }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        listOfNotNull(
                            review.show?.let { "Serie" to it.item.title }, review.movie?.let { "Película" to it.item.title },
                            review.genres.firstOrNull()?.let { "Género" to it.name }, review.person?.let { "Reparto" to it.person.name },
                        ).forEach { (label, value) ->
                            Row(Modifier.padding(vertical = 3.dp)) {
                                Small(label, Modifier.width(92.dp), size = 15.sp, alpha = 0.66f)
                                Text(value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        BundledImages.get("bambi_wordmark.png")?.let { androidx.compose.foundation.Image(it, null, Modifier.height(24.dp)) }
                    }
                }
            }
            Column(Modifier.widthIn(max = 420.dp)) {
                Big("Y a por otro", 84.sp, Modifier.enter(1))
                Small("Guarda tu tarjeta para compartirla donde quieras.", Modifier.enter(2), size = 22.sp)
                Spacer(Modifier.height(26.dp))
                PillButton("Guardar la imagen", AppIcons.Add, primary = true) {
                    scope.launch {
                        val image = runCatching { layer.toImageBitmap().toAwtImage() }.getOrNull()
                        val saved = withContext(Dispatchers.IO) {
                            runCatching {
                                val file = File(picturesDir(), "Tu ${stats.year} en Bambi - ${profile.name.filter { it.isLetterOrDigit() || it == ' ' }.trim().ifBlank { "perfil" }}.png")
                                file.parentFile.mkdirs()
                                check(javax.imageio.ImageIO.write(image!!, "png", file))
                                file
                            }.getOrNull()
                        }
                        onNotice(if (saved != null) "Guardada en ${saved.parentFile}" else "No se ha podido guardar la imagen")
                        saved?.let { f -> runCatching { java.awt.Desktop.getDesktop().open(f.parentFile) } }
                    }
                }
            }
        }
    }
}

private fun picturesDir(): File = File(System.getProperty("user.home"), "Pictures").takeIf { it.isDirectory } ?: File(System.getProperty("user.home"))
