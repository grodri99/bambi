package com.shieldstream.tv.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.YearReview
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.LocalLightweightUi

/** «Tu año en Bambi»: tarjetas a pantalla completa que pasan solas, como las historias del móvil. */
@Composable
fun YearReviewScreen(viewModel: YearReviewViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val shareUrl by viewModel.shareUrl.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocusWithRetry() }
    var onKey by remember { mutableStateOf<((Key) -> Boolean)?>(null) }
    Box(
        Modifier
            .fillMaxSize()
            .background(AppColors.ScreenGradient)
            .onPreviewKeyEvent { event -> event.type == KeyEventType.KeyDown && onKey?.invoke(event.key) == true }
            .focusRequester(focus)
            .focusable(),
    ) {
        when (val current = state) {
            YearUiState.Loading -> YearMessage(localizedStringResource(StringsR.string.year_loading), loading = true)
            YearUiState.Empty -> YearMessage(localizedStringResource(StringsR.string.year_empty))
            YearUiState.Failed -> {
                onKey = { key ->
                    (key == Key.DirectionCenter || key == Key.Enter).also { if (it) viewModel.load() }
                }
                YearMessage(localizedStringResource(StringsR.string.year_failed))
            }
            is YearUiState.Ready -> Stories(
                review = current.review,
                viewModel = viewModel,
                shareUrl = shareUrl,
                setOnKey = { onKey = it },
            )
        }
    }
}

@Composable
private fun YearMessage(text: String, loading: Boolean = false) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(horizontal = 120.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(color = AppColors.Accent, modifier = Modifier.size(44.dp))
            Spacer(Modifier.height(24.dp))
        }
        Text(text, color = Color.White, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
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
private fun Stories(review: YearReview, viewModel: YearReviewViewModel, shareUrl: String?, setOnKey: ((Key) -> Boolean) -> Unit) {
    val slides = remember(review) { slidesOf(review) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val last = index == slides.lastIndex

    LaunchedEffect(index) { progress.snapTo(0f) }
    LaunchedEffect(index, paused, last) {
        if (paused) return@LaunchedEffect
        if (last) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        val left = (SLIDE_MS * (1f - progress.value)).toInt().coerceAtLeast(1)
        progress.animateTo(1f, tween(left, easing = LinearEasing))
        index++
    }
    LaunchedEffect(slides) {
        setOnKey { key ->
            when (key) {
                Key.DirectionRight -> {
                    if (index < slides.lastIndex) index++
                    true
                }
                Key.DirectionLeft -> {
                    if (index > 0) index--
                    true
                }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                    if (index == slides.lastIndex) {
                        index = 0
                        paused = false
                    } else {
                        paused = !paused
                    }
                    true
                }
                else -> false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        key(index) {
            YearSlideContent(slides[index], review, viewModel, shareUrl)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 22.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                slides.indices.forEach { i ->
                    Box(Modifier.weight(1f).height(3.dp).background(Color.White.copy(alpha = 0.28f), AppShapes.Pill)) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth()
                                .graphicsLayer {
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                                    scaleX = if (i < index) 1f else if (i == index) progress.value else 0f
                                }
                                .background(Color.White, AppShapes.Pill),
                        )
                    }
                }
            }
            if (paused) {
                Spacer(Modifier.height(10.dp))
                Icon(AppIcons.Pause, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Entra subiendo un poco y encendiéndose, [order] pasos después que lo primero. */
@Composable
internal fun Modifier.enter(order: Int = 0): Modifier {
    if (LocalLightweightUi.current) return this
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(520, delayMillis = 90 + order * 150, easing = FastOutSlowInEasing)) }
    return graphicsLayer {
        alpha = shown.value
        translationY = (1f - shown.value) * 26.dp.toPx()
    }
}

/** De 0 a [target] frenando al llegar. */
@Composable
internal fun countUp(target: Int, order: Int = 0): Int {
    if (LocalLightweightUi.current) return target
    val value = remember(target) { Animatable(0f) }
    LaunchedEffect(target) { value.animateTo(1f, tween(1_300, delayMillis = 120 + order * 150, easing = FastOutSlowInEasing)) }
    return (target * value.value).toInt()
}

private const val SLIDE_MS = 9_000f
