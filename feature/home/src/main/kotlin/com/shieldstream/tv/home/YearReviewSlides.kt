package com.shieldstream.tv.home

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.model.DayMoment
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.YearReview
import com.shieldstream.tv.model.YearTitle
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedPluralResource
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.ProfileAvatar
import com.shieldstream.tv.ui.component.QrCode
import com.shieldstream.tv.ui.component.TitleLogo
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.DisplayFont
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date

@Composable
internal fun YearSlideContent(slide: YearSlide, review: YearReview, viewModel: YearReviewViewModel, shareUrl: String?) {
    when (slide) {
        YearSlide.COVER -> CoverSlide(review, viewModel)
        YearSlide.HOURS -> HoursSlide(review)
        YearSlide.COUNTS -> CountsSlide(review)
        YearSlide.SHOW -> review.show?.let { ShowSlide(it, review.otherShows) }
        YearSlide.MOVIE -> review.movie?.let { MovieSlide(it) }
        YearSlide.GENRES -> GenresSlide(review)
        YearSlide.PERSON -> PersonSlide(review)
        YearSlide.WHEN -> WhenSlide(review)
        YearSlide.SUMMARY -> SummarySlide(review, viewModel, shareUrl)
    }
}

/** Fondo de color: el del perfil girado [turn] grados, distinto en cada tarjeta, con el año enorme detrás. */
@Composable
private fun ColorSlide(turn: Float, year: Int, content: @Composable BoxScope.() -> Unit) {
    val accent = AppColors.Accent
    val brush = remember(accent, turn) {
        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(accent.toArgb(), it) }
        fun tone(shift: Float, saturation: Float, value: Float) = Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + turn + shift + 360f) % 360f, saturation, value)))
        Brush.linearGradient(listOf(tone(0f, 0.84f, 0.7f), tone(-20f, 0.88f, 0.36f), tone(-38f, 0.9f, 0.12f)))
    }
    Box(Modifier.fillMaxSize().background(brush)) {
        Text(
            text = (year % 100).toString().padStart(2, '0'),
            fontFamily = DisplayFont,
            fontSize = 720.sp,
            lineHeight = 720.sp,
            color = Color.White.copy(alpha = 0.055f),
            softWrap = false,
            modifier = Modifier.align(Alignment.CenterEnd).wrapContentHeight(unbounded = true).offset(x = 40.dp, y = 30.dp),
        )
        content()
    }
}

@Composable
private fun Big(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = Color.White, align: TextAlign = TextAlign.Start, lines: Int = 1) {
    Text(
        text = text.uppercase(Lang.locale),
        fontFamily = DisplayFont,
        fontSize = size,
        lineHeight = size * 0.96f,
        color = color,
        textAlign = align,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun Small(text: String, modifier: Modifier = Modifier, size: TextUnit = 20.sp, alpha: Float = 0.86f, align: TextAlign = TextAlign.Start) {
    Text(
        text = text,
        color = Color.White.copy(alpha = alpha),
        fontSize = size,
        lineHeight = size * 1.35f,
        letterSpacing = 0.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = align,
        modifier = modifier,
    )
}

@Composable
private fun CoverSlide(review: YearReview, viewModel: YearReviewViewModel) = ColorSlide(0f, review.stats.year) {
    PosterWall(review.posters, Modifier.align(Alignment.CenterEnd))
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.62f to Color.Transparent)))
    Column(Modifier.align(Alignment.CenterStart).padding(start = 72.dp)) {
        val profile = viewModel.profile
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.enter()) {
            ProfileAvatar(initial = profile.initial, avatar = profile.avatar, image = profile.avatarImage, size = 44.dp)
            Spacer(Modifier.width(14.dp))
            Small(profile.name, size = 22.sp)
        }
        Spacer(Modifier.height(14.dp))
        Big(localizedStringResource(StringsR.string.year_cover, review.stats.year.toString()), 150.sp, Modifier.enter(1))
        Big(localizedStringResource(StringsR.string.year_cover_app), 64.sp, Modifier.enter(2))
        Spacer(Modifier.height(18.dp))
        Small(localizedStringResource(StringsR.string.year_cover_hint), Modifier.enter(4), size = 16.sp, alpha = 0.66f)
    }
}

/** Muro de carátulas inclinado que sube despacio. */
@Composable
private fun PosterWall(posters: List<String>, modifier: Modifier = Modifier) {
    if (posters.size < 6) return
    val moving = !LocalLightweightUi.current
    val drift = remember { Animatable(0f) }
    LaunchedEffect(Unit) { if (moving) drift.animateTo(1f, tween(16_000, easing = LinearEasing)) }
    val columns = 3
    val perColumn = 5
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .offset(x = 40.dp)
            .requiredHeight(980.dp)
            .graphicsLayer { rotationZ = 11f },
    ) {
        repeat(columns) { column ->
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .wrapContentHeight(unbounded = true)
                    .graphicsLayer {
                        val direction = if (column % 2 == 0) -1f else 1f
                        translationY = (direction * drift.value * 60f + if (column % 2 == 0) 0f else -70f).dp.toPx()
                    },
            ) {
                repeat(perColumn) { row ->
                    AsyncImage(
                        model = posters[(column * perColumn + row) % posters.size],
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(136.dp, 204.dp).clip(AppShapes.Small).background(Color.White.copy(alpha = 0.08f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun HoursSlide(review: YearReview) = ColorSlide(22f, review.stats.year) {
    val hours = review.stats.minutes / 60
    Column(Modifier.align(Alignment.CenterStart).padding(start = 72.dp)) {
        Small(localizedStringResource(StringsR.string.year_hours_before), Modifier.enter(), size = 26.sp)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.enter(1)) {
            Big(countUp(hours, 1).toString(), 250.sp)
            Spacer(Modifier.width(18.dp))
            Big(localizedPluralResource(StringsR.plurals.year_hours, hours), 84.sp, Modifier.padding(bottom = 34.dp))
        }
        val days = review.stats.minutes / 1440f
        Small(
            when {
                days >= 2f -> localizedStringResource(StringsR.string.year_hours_days, String.format(Lang.locale, if (days >= 10f) "%.0f" else "%.1f", days))
                days >= 1f -> localizedStringResource(StringsR.string.year_hours_day)
                else -> localizedStringResource(StringsR.string.year_hours_few)
            },
            Modifier.enter(4),
            size = 24.sp,
        )
    }
}

@Composable
private fun CountsSlide(review: YearReview) = ColorSlide(230f, review.stats.year) {
    val stats = review.stats
    Column(Modifier.align(Alignment.CenterStart).padding(start = 72.dp, end = 72.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(64.dp)) {
            if (stats.movies > 0) Count(stats.movies, localizedPluralResource(StringsR.plurals.year_movies, stats.movies), 0)
            if (stats.episodes > 0) Count(stats.episodes, localizedPluralResource(StringsR.plurals.year_episodes, stats.episodes), 1)
            if (stats.shows > 0) Count(stats.shows, localizedPluralResource(StringsR.plurals.year_shows, stats.shows), 2)
        }
        Spacer(Modifier.height(30.dp))
        Small(localizedPluralResource(StringsR.plurals.year_active_days, stats.activeDays, stats.activeDays), Modifier.enter(5), size = 24.sp)
    }
}

@Composable
private fun Count(value: Int, label: String, order: Int) {
    Column(Modifier.enter(order)) {
        Big(countUp(value, order).toString(), 170.sp)
        Small(label, size = 26.sp)
    }
}

/** Un título a pantalla completa. */
@Composable
private fun TitleSlide(title: YearTitle, heading: String, line: String, footer: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val zoom = remember { Animatable(1.08f) }
        val lightweight = LocalLightweightUi.current
        LaunchedEffect(Unit) { if (lightweight) zoom.snapTo(1f) else zoom.animateTo(1f, tween(1_600, easing = FastOutSlowInEasing)) }
        AsyncImage(
            model = BackdropUrls.fullScreen(title.item.backdropUrl, lightweight = lightweight, highRes = false),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.value
                scaleY = zoom.value
            },
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.86f), 0.5f to Color.Black.copy(alpha = 0.45f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 72.dp, bottom = 56.dp)) {
            Big(
                heading,
                24.sp,
                Modifier.enter().background(AppColors.Accent, AppShapes.Badge).padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 3.dp),
                color = AppColors.OnAccent,
            )
            Spacer(Modifier.height(16.dp))
            val logo = title.logoUrl
            if (logo != null) {
                TitleLogo(logo, title.item.title, Alignment.BottomStart, Modifier.size(440.dp, 150.dp).enter(1))
            } else {
                Big(title.item.title, 92.sp, Modifier.widthIn(max = 700.dp).enter(1), lines = 2)
            }
            Spacer(Modifier.height(18.dp))
            Small(line, Modifier.enter(3), size = 24.sp)
            footer()
        }
    }
}

@Composable
private fun ShowSlide(show: YearTitle, others: List<YearTitle>) = TitleSlide(
    title = show,
    heading = localizedStringResource(StringsR.string.year_show),
    line = localizedPluralResource(StringsR.plurals.year_show_episodes, show.plays, show.plays) + "  ·  " + hoursText(show.minutes),
) {
    if (others.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Small(
            localizedStringResource(StringsR.string.year_show_others, others.joinToString(", ") { it.item.title }),
            Modifier.widthIn(max = 760.dp).enter(5),
            size = 16.sp,
            alpha = 0.68f,
        )
    }
}

@Composable
private fun MovieSlide(movie: YearTitle) = TitleSlide(
    title = movie,
    heading = localizedStringResource(StringsR.string.year_movie),
    line = if (movie.plays > 1) {
        localizedStringResource(StringsR.string.year_movie_again, movie.plays)
    } else {
        localizedStringResource(StringsR.string.year_movie_best, String.format(Lang.locale, "%.1f", movie.item.rating ?: 0f))
    },
)

@Composable
private fun GenresSlide(review: YearReview) = ColorSlide(285f, review.stats.year) {
    val total = review.genres.sumOf { it.minutes }.coerceAtLeast(1)
    val top = review.genres.first().minutes.coerceAtLeast(1)
    Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 72.dp).fillMaxWidth()) {
        Small(localizedStringResource(StringsR.string.year_genre_before), Modifier.enter(), size = 24.sp)
        Big(review.genres.first().name, 118.sp, Modifier.enter(1))
        Spacer(Modifier.height(22.dp))
        review.genres.forEachIndexed { index, genre ->
            GenreBar(genre.name, genre.minutes.toFloat() / top, genre.minutes * 100 / total, index)
            Spacer(Modifier.height(11.dp))
        }
    }
}

@Composable
private fun GenreBar(name: String, fraction: Float, percent: Int, order: Int) {
    val grown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, tween(800, delayMillis = 450 + order * 120, easing = FastOutSlowInEasing)) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.enter(2 + order)) {
        Small(name, Modifier.width(232.dp), size = 18.sp)
        Box(Modifier.width(420.dp).height(16.dp)) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth((fraction * grown.value).coerceIn(0.01f, 1f))
                    .background(Color.White.copy(alpha = if (order == 0) 1f else 0.55f), AppShapes.Pill),
            )
        }
        Spacer(Modifier.width(16.dp))
        Small("$percent %", size = 18.sp, alpha = 0.8f)
    }
}

@Composable
private fun PersonSlide(review: YearReview) = ColorSlide(332f, review.stats.year) {
    val person = review.person ?: return@ColorSlide
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 72.dp)) {
        AsyncImage(
            model = person.person.photoUrl?.replace("/w185/", "/h632/"),
            contentDescription = person.person.name,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier.enter().size(270.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)).border(4.dp, Color.White, CircleShape),
        )
        Spacer(Modifier.width(48.dp))
        Column {
            Small(localizedStringResource(StringsR.string.year_person_before), Modifier.enter(1), size = 24.sp)
            Big(person.person.name, 78.sp, Modifier.enter(2), lines = 2)
            Spacer(Modifier.height(6.dp))
            if (person.titles.size > 1) {
                Small(localizedStringResource(StringsR.string.year_person_titles, person.titles.size), Modifier.enter(3), size = 22.sp)
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.enter(4)) {
                person.titles.take(5).forEach {
                    AsyncImage(
                        model = it.posterUrl,
                        contentDescription = it.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(82.dp, 123.dp).clip(AppShapes.Image).background(Color.White.copy(alpha = 0.1f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun WhenSlide(review: YearReview) = ColorSlide(195f, review.stats.year) {
    val stats = review.stats
    val best = stats.months.indices.maxBy { stats.months[it] }
    val names = remember { java.text.DateFormatSymbols.getInstance(Lang.locale) }
    Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 72.dp)) {
        Small(localizedStringResource(StringsR.string.year_month_before), Modifier.enter(), size = 24.sp)
        Big(names.months[best], 104.sp, Modifier.enter(1))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.height(170.dp).enter(2)) {
            val top = stats.months[best].coerceAtLeast(1)
            stats.months.forEachIndexed { month, minutes ->
                val grown = remember { Animatable(0f) }
                LaunchedEffect(Unit) { grown.animateTo(1f, tween(700, delayMillis = 350 + month * 50, easing = FastOutSlowInEasing)) }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom, modifier = Modifier.fillMaxHeight().width(38.dp)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height((minutes.toFloat() / top * grown.value * 138f).coerceAtLeast(4f).dp)
                            .background(Color.White.copy(alpha = if (month == best) 1f else 0.42f), AppShapes.Badge),
                    )
                    Spacer(Modifier.height(6.dp))
                    Small(names.shortMonths[month].take(1).uppercase(Lang.locale), size = 14.sp, alpha = if (month == best) 1f else 0.6f)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        val day = remember(stats.busiestDay) { SimpleDateFormat(if (Lang.isEnglish) "MMMM d" else "d 'de' MMMM", Lang.locale).format(Date(stats.busiestDay)) }
        Small(localizedStringResource(StringsR.string.year_busiest, day, hoursText(stats.busiestDayMinutes)), Modifier.enter(6), size = 19.sp)
        if (stats.streakDays >= 3) {
            Small(localizedStringResource(StringsR.string.year_streak, stats.streakDays), Modifier.enter(7), size = 19.sp)
        }
        Small(
            localizedStringResource(
                when (stats.moment) {
                    DayMoment.MORNING -> StringsR.string.year_moment_morning
                    DayMoment.AFTERNOON -> StringsR.string.year_moment_afternoon
                    DayMoment.EVENING -> StringsR.string.year_moment_evening
                    DayMoment.NIGHT -> StringsR.string.year_moment_night
                },
            ),
            Modifier.enter(8),
            size = 19.sp,
        )
    }
}

@Composable
private fun SummarySlide(review: YearReview, viewModel: YearReviewViewModel, shareUrl: String?) = ColorSlide(0f, review.stats.year) {
    val layer = rememberGraphicsLayer()
    var capturing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (shareUrl != null) return@LaunchedEffect
        // Que hayan llegado las carátulas antes de hacerle la foto.
        delay(CAPTURE_DELAY_MS)
        capturing = true
        repeat(3) { withFrameNanos { } }
        val png = runCatching {
            val bitmap = layer.toImageBitmap().asAndroidBitmap()
            withContext(Dispatchers.Default) {
                val plain = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ByteArrayOutputStream().also { plain.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            }
        }.onFailure { android.util.Log.w("YearReview", "Sin imagen para compartir: ${it.message}") }.getOrNull()
        capturing = false
        if (png != null) viewModel.share(png)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(72.dp),
        modifier = Modifier.align(Alignment.Center).padding(top = 14.dp),
    ) {
        SummaryCard(
            review,
            viewModel,
            Modifier.enter().drawWithContent {
                if (capturing) {
                    // Al doble de tamaño: en el móvil se mira de cerca.
                    layer.record(size = IntSize((size.width * 2).toInt(), (size.height * 2).toInt())) {
                        scale(2f, pivot = Offset.Zero) { this@drawWithContent.drawContent() }
                    }
                }
                drawContent()
            },
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(250.dp).enter(2)) {
            Box(Modifier.size(190.dp).background(Color.White, AppShapes.Panel).padding(17.dp), contentAlignment = Alignment.Center) {
                if (shareUrl != null) QrCode(shareUrl, Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(18.dp))
            Small(localizedStringResource(StringsR.string.year_share), size = 20.sp, align = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Small(localizedStringResource(StringsR.string.year_share_hint), size = 14.sp, alpha = 0.66f, align = TextAlign.Center)
        }
    }
}

/** El resumen en una tarjeta: es la imagen que se lleva al móvil. */
@Composable
private fun SummaryCard(review: YearReview, viewModel: YearReviewViewModel, modifier: Modifier = Modifier) {
    val stats = review.stats
    Column(
        modifier
            .width(330.dp)
            .background(Brush.verticalGradient(listOf(AppColors.Accent, AppColors.AccentDark, Color(0xFF0B0B0E))), AppShapes.Panel)
            .padding(horizontal = 22.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Small(viewModel.profile.name, size = 14.sp)
                Big(localizedStringResource(StringsR.string.year_cover, stats.year.toString()), 50.sp)
            }
            ProfileAvatar(initial = viewModel.profile.initial, avatar = viewModel.profile.avatar, image = viewModel.profile.avatarImage, size = 46.dp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOfNotNull(review.show, review.movie).ifEmpty { review.otherShows }.take(2).forEach {
                AsyncImage(
                    model = it.item.posterUrl,
                    contentDescription = it.item.title,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.weight(1f).height(138.dp).clip(AppShapes.Small).background(Color.Black.copy(alpha = 0.3f)),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Fact((stats.minutes / 60).toString(), localizedPluralResource(StringsR.plurals.year_hours, stats.minutes / 60))
            if (stats.movies > 0) Fact(stats.movies.toString(), localizedPluralResource(StringsR.plurals.year_movies, stats.movies))
            if (stats.episodes > 0) Fact(stats.episodes.toString(), localizedPluralResource(StringsR.plurals.year_episodes, stats.episodes))
        }
        Spacer(Modifier.height(6.dp))
        review.show?.let { Line(localizedStringResource(StringsR.string.year_line_show), it.item.title) }
        review.movie?.let { Line(localizedStringResource(StringsR.string.year_line_movie), it.item.title) }
        review.genres.firstOrNull()?.let { Line(localizedStringResource(StringsR.string.year_line_genre), it.name) }
        review.person?.let { Line(localizedStringResource(StringsR.string.year_line_person), it.person.name) }
        Spacer(Modifier.height(8.dp))
        Big("Bambi", 20.sp, color = Color.White.copy(alpha = 0.72f))
    }
}

@Composable
private fun Fact(value: String, label: String) {
    Column {
        Big(value, 40.sp)
        Small(label, size = 12.sp, alpha = 0.76f)
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.sp, modifier = Modifier.width(66.dp))
        Text(value, color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** «31 horas», «1 hora» o, si no llega, «45 minutos». */
@Composable
private fun hoursText(minutes: Int): String {
    val hours = Math.round(minutes / 60f)
    return if (hours < 1) "$minutes min" else "$hours " + localizedPluralResource(StringsR.plurals.year_hours, hours)
}

private const val CAPTURE_DELAY_MS = 2_600L
