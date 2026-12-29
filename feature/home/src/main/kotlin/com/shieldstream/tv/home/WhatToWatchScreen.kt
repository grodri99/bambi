package com.shieldstream.tv.home

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.TitleFacts
import com.shieldstream.tv.model.WatchCompany
import com.shieldstream.tv.model.WatchMood
import com.shieldstream.tv.model.WatchTime
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.CardFacts
import com.shieldstream.tv.ui.component.GridCard
import com.shieldstream.tv.ui.component.LandscapeHeight
import com.shieldstream.tv.ui.component.LandscapeWidth
import com.shieldstream.tv.ui.component.ProvidePivotScroll
import com.shieldstream.tv.ui.component.TitleLogo
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.keepHorizontalFocus
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.DisplayFont
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import kotlinx.coroutines.delay

/** Las filas de la pantalla, de arriba abajo. */
private enum class Zone { MOOD, TIME, COMPANY, IDEAS }

/**
 * «¿Qué vemos?»: tres preguntas (ánimo, tiempo y compañía) y debajo lo que encaja. OK elige la respuesta, que se queda en
 * rojo; pasar por encima no cambia nada.
 */
@Composable
fun WhatToWatchScreen(
    onOpenItem: (CatalogItem) -> Unit,
    onPlay: (CatalogItem) -> Unit,
    viewModel: WhatToWatchViewModel = hiltViewModel(),
) {
    val pick by viewModel.pick.collectAsStateWithLifecycle()
    val ideas by viewModel.ideas.collectAsStateWithLifecycle()
    var zone by rememberSaveable { mutableStateOf(Zone.MOOD) }
    val requesters = remember { Zone.entries.associateWith { FocusRequester() } }
    LaunchedEffect(Unit) { requesters.getValue(zone).requestFocusWithRetry() }

    val ready = ideas as? WatchIdeas.Ready
    // La idea en la que está el foco; con el foco arriba, la primera.
    var index by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(ready?.pick) { if (zone != Zone.IDEAS) index = 0 }
    val item = ready?.items?.getOrNull(if (zone == Zone.IDEAS) index else 0)

    fun move(step: Int): Boolean {
        val target = Zone.entries.getOrNull(zone.ordinal + step) ?: return true
        if (target == Zone.IDEAS && ready?.items.isNullOrEmpty() && ideas !is WatchIdeas.Failed) return true
        runCatching { requesters.getValue(target).requestFocus() }
        return true
    }

    // Los datos del título se apagan al cambiar y se encienden con los nuevos, a la vez que el fondo.
    var shown by remember { mutableStateOf<Pair<CatalogItem, TitleFacts?>?>(null) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(item?.key) {
        if (shown?.first?.key != item?.key) visible = false
        if (item == null) return@LaunchedEffect
        if (shown != null) delay(PANEL_SETTLE_MS)
        viewModel.facts.ensure(item)
        shown = item to viewModel.facts.await(item)
        visible = true
    }

    Box(Modifier.fillMaxSize().background(AppColors.ScreenGradient)) {
        if (!LocalLightweightUi.current) {
            HomeBackdrop(url = item?.backdropUrl)
            Box(Modifier.fillMaxSize().background(TextShade).background(QuestionsShade))
        }
        Column(
            Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> move(-1)
                    Key.DirectionDown -> move(1)
                    else -> false
                }
            },
        ) {
            Text(
                text = localizedStringResource(StringsR.string.what_to_watch).uppercase(Lang.locale),
                fontFamily = DisplayFont,
                fontSize = 34.sp,
                color = Color.White,
                modifier = Modifier.padding(start = ContentStart, top = 24.dp, bottom = 8.dp),
            )
            Question(
                label = localizedStringResource(StringsR.string.what_mood),
                answers = WatchMood.entries,
                selected = pick.mood,
                name = { localizedStringResource(it.label) },
                requester = requesters.getValue(Zone.MOOD),
                onEnter = { zone = Zone.MOOD },
                onSelect = viewModel::mood,
            )
            Question(
                label = localizedStringResource(StringsR.string.what_time),
                answers = WatchTime.entries,
                selected = pick.time,
                name = { localizedStringResource(it.label) },
                requester = requesters.getValue(Zone.TIME),
                onEnter = { zone = Zone.TIME },
                onSelect = viewModel::time,
            )
            Question(
                label = localizedStringResource(StringsR.string.what_company),
                answers = WatchCompany.entries,
                selected = pick.company,
                name = { localizedStringResource(it.label) },
                requester = requesters.getValue(Zone.COMPANY),
                onEnter = { zone = Zone.COMPANY },
                onSelect = viewModel::company,
                extra = Extra(localizedStringResource(StringsR.string.what_other_ideas), AppIcons.Replay, viewModel::otherIdeas),
            )
            IdeaPanel(
                shown = shown,
                overview = shown?.first?.let(viewModel.facts::overview).orEmpty(),
                reason = shown?.first?.let { reasonFor(it, it.key in viewModel.listed) },
                visible = visible,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(start = ContentStart, bottom = 14.dp),
            )
            Box(Modifier.fillMaxWidth().height(LandscapeHeight + 34.dp)) {
                when (val state = ideas) {
                    WatchIdeas.Loading -> IdeasSkeleton()
                    WatchIdeas.Failed -> Notice(localizedStringResource(StringsR.string.what_failed)) {
                        TvButton(
                            localizedStringResource(StringsR.string.home_retry),
                            onClick = viewModel::retry,
                            modifier = Modifier.focusRequester(requesters.getValue(Zone.IDEAS)).onFocusChanged { if (it.isFocused) zone = Zone.IDEAS },
                        )
                    }
                    is WatchIdeas.Ready -> if (state.items.isEmpty()) {
                        Notice(localizedStringResource(StringsR.string.what_nothing))
                    } else {
                        key(state.pick) {
                            Ideas(
                                items = state.items,
                                facts = viewModel.facts,
                                index = index,
                                requester = requesters.getValue(Zone.IDEAS),
                                onFocused = {
                                    zone = Zone.IDEAS
                                    index = it
                                },
                                onOpen = onOpenItem,
                                onPlay = onPlay,
                            )
                        }
                    }
                }
            }
        }
    }
}

private class Extra(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** Una pregunta con sus respuestas en fila. Se elige con OK. */
@Composable
private fun <T : Any> Question(
    label: String,
    answers: List<T>,
    selected: T,
    name: @Composable (T) -> String,
    requester: FocusRequester,
    onEnter: () -> Unit,
    onSelect: (T) -> Unit,
    extra: Extra? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(42.dp)) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 14.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(start = ContentStart).width(QuestionWidth),
        )
        val state = rememberLazyListState(initialFirstVisibleItemIndex = (answers.indexOf(selected) - 4).coerceAtLeast(0))
        LazyRow(
            state = state,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(end = ContentStart),
            modifier = Modifier.fillMaxWidth().fadeStart(state).keepHorizontalFocus(),
        ) {
            itemsIndexed(answers) { _, answer ->
                Answer(
                    text = name(answer),
                    selected = answer == selected,
                    onFocused = onEnter,
                    onClick = { onSelect(answer) },
                    modifier = if (answer == selected) Modifier.focusRequester(requester) else Modifier,
                )
            }
            if (extra != null) {
                item(key = "extra") {
                    Spacer(Modifier.width(18.dp))
                    Answer(text = extra.label, selected = false, icon = extra.icon, onFocused = onEnter, onClick = extra.onClick)
                }
            }
        }
    }
}

@Composable
private fun Answer(
    text: String,
    selected: Boolean,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val ink = when {
        selected -> Color.White
        focused -> Color.Black
        else -> Color.White.copy(alpha = 0.72f)
    }
    val background = when {
        // Elegida se ve roja también con el foco encima, que lleva entonces el borde blanco.
        selected -> AppColors.Accent.copy(alpha = if (focused) 1f else 0.5f)
        focused -> Color.White
        else -> Color.White.copy(alpha = 0.1f)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(background, AppShapes.Pill)
            .then(if (selected) Modifier.border(if (focused) 2.dp else 1.dp, if (focused) Color.White else AppColors.Accent, AppShapes.Pill) else Modifier)
            .onFocusChanged {
                val gained = it.isFocused && !focused
                focused = it.isFocused
                if (gained) onFocused()
            }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 6.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, color = ink, fontSize = 14.sp, letterSpacing = 0.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Logo, datos y por qué sale el título elegido. */
@Composable
private fun IdeaPanel(shown: Pair<CatalogItem, TitleFacts?>?, overview: String, reason: Reason?, visible: Boolean, modifier: Modifier = Modifier) {
    val alpha by animateFloatAsState(
        if (visible) 1f else 0f,
        if (LocalLightweightUi.current) snap() else tween(if (visible) 220 else 90),
        label = "ideaPanel",
    )
    Column(modifier.graphicsLayer { this.alpha = alpha }, verticalArrangement = Arrangement.Bottom) {
        val (item, facts) = shown ?: return@Column
        val logo = facts?.logoUrl
        if (logo != null) {
            TitleLogo(logo, contentDescription = item.title, alignment = Alignment.BottomStart, modifier = Modifier.size(280.dp, 70.dp))
        } else {
            Text(
                text = item.title.uppercase(Lang.locale),
                fontFamily = DisplayFont,
                fontSize = 38.sp,
                lineHeight = 38.sp,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 460.dp),
            )
        }
        Spacer(Modifier.height(9.dp))
        TitleMeta(item.type, facts?.genres?.firstOrNull(), item.year, facts?.duration, facts?.ageRating, item.rating)
        if (reason != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = localizedStringResource(reason.text),
                color = Color.White,
                fontSize = 13.5.sp,
                letterSpacing = 0.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        if (overview.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = overview,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 13.sp,
                letterSpacing = 0.sp,
                lineHeight = 17.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 440.dp),
            )
        }
    }
}

@Composable
private fun Ideas(
    items: List<CatalogItem>,
    facts: CardFacts,
    index: Int,
    requester: FocusRequester,
    onFocused: (Int) -> Unit,
    onOpen: (CatalogItem) -> Unit,
    onPlay: (CatalogItem) -> Unit,
) {
    val target = index.coerceIn(items.indices)
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.onFocusChanged { focused = it.hasFocus }) {
        ProvidePivotScroll(leading = ContentStart) {
            LazyRow(
                state = rememberLazyListState(initialFirstVisibleItemIndex = target),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = PaddingValues(horizontal = ContentStart, vertical = 5.dp),
                modifier = Modifier.fillMaxWidth().keepHorizontalFocus(),
            ) {
                itemsIndexed(items, key = { _, item -> item.key }) { position, item ->
                    GridCard(
                        item = item,
                        facts = facts,
                        onClick = { onOpen(item) },
                        onLongClick = { onPlay(item) },
                        poster = false,
                        onFocused = { onFocused(position) },
                        modifier = if (position == target) Modifier.focusRequester(requester) else Modifier,
                    )
                }
            }
        }
        if (focused) {
            Text(
                text = localizedStringResource(StringsR.string.what_hint),
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 12.sp,
                modifier = Modifier.padding(start = ContentStart, top = 1.dp),
            )
        }
    }
}

@Composable
private fun IdeasSkeleton() {
    val alpha = delayedSkeletonAlpha() * skeletonPulse()
    Row(
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.padding(start = ContentStart, top = 5.dp).graphicsLayer { this.alpha = alpha },
    ) { repeat(7) { Box(Modifier.size(LandscapeWidth, LandscapeHeight).background(SkeletonColor, AppShapes.Image)) } }
}

@Composable
private fun Notice(text: String, action: @Composable () -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.padding(start = ContentStart, top = 26.dp),
    ) {
        Text(text, color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
        action()
    }
}

/** Por qué merece la pena, en una frase. */
internal enum class Reason(@StringRes val text: Int) {
    LISTED(StringsR.string.what_reason_listed),
    ACCLAIMED(StringsR.string.what_reason_acclaimed),
    NEW(StringsR.string.what_reason_new),
    CLASSIC(StringsR.string.what_reason_classic),
    LIKED(StringsR.string.what_reason_liked),
}

internal fun reasonFor(item: CatalogItem, listed: Boolean, year: Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)): Reason? {
    val released = item.year ?: year
    return when {
        listed -> Reason.LISTED
        (item.rating ?: 0f) >= 8.2f -> Reason.ACCLAIMED
        released >= year -> Reason.NEW
        released <= 1995 -> Reason.CLASSIC
        (item.rating ?: 0f) >= 7.5f -> Reason.LIKED
        else -> null
    }
}

@get:StringRes
private val WatchMood.label: Int
    get() = when (this) {
        WatchMood.LAUGH -> StringsR.string.mood_laugh
        WatchMood.THRILL -> StringsR.string.mood_thrill
        WatchMood.ACTION -> StringsR.string.mood_action
        WatchMood.CRY -> StringsR.string.mood_cry
        WatchMood.LOVE -> StringsR.string.mood_love
        WatchMood.FEAR -> StringsR.string.mood_fear
        WatchMood.MYSTERY -> StringsR.string.mood_mystery
        WatchMood.THINK -> StringsR.string.mood_think
        WatchMood.ESCAPE -> StringsR.string.mood_escape
        WatchMood.REAL -> StringsR.string.mood_real
        WatchMood.CLASSIC -> StringsR.string.mood_classic
        WatchMood.ANYTHING -> StringsR.string.mood_anything
    }

@get:StringRes
private val WatchTime.label: Int
    get() = when (this) {
        WatchTime.ANY -> StringsR.string.time_any
        WatchTime.EPISODE -> StringsR.string.time_episode
        WatchTime.SHORT -> StringsR.string.time_short
        WatchTime.MEDIUM -> StringsR.string.time_medium
        WatchTime.LONG -> StringsR.string.time_long
    }

@get:StringRes
private val WatchCompany.label: Int
    get() = when (this) {
        WatchCompany.ALONE -> StringsR.string.company_alone
        WatchCompany.COUPLE -> StringsR.string.company_couple
        WatchCompany.FRIENDS -> StringsR.string.company_friends
        WatchCompany.FAMILY -> StringsR.string.company_family
    }

/** Lo que se ha ido por la izquierda se apaga antes de llegar a la pregunta. */
private fun Modifier.fadeStart(state: LazyListState): Modifier =
    graphicsLayer { compositingStrategy = if (state.canScrollBackward) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .drawWithContent {
            drawContent()
            if (state.canScrollBackward) {
                val width = 34.dp.toPx()
                drawRect(
                    Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = width),
                    size = Size(width, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }

/** Oscurece la parte de las preguntas: encima de una imagen clara no se leían. */
private val QuestionsShade = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.62f),
    0.36f to Color.Black.copy(alpha = 0.5f),
    0.52f to Color.Transparent,
)

/** Lo mismo con los datos del título, que van a la izquierda. */
private val TextShade = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = 0.6f),
    0.3f to Color.Black.copy(alpha = 0.42f),
    0.58f to Color.Transparent,
)

private val QuestionWidth = 104.dp
private const val PANEL_SETTLE_MS = 80L
