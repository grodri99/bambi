package com.shieldstream.tv.desktop

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality

private const val ALL = "todas"

/**
 * Fuentes a pantalla completa, como en la tele: a la izquierda, todas o las de cada buscador con cuántas trae; a la
 * derecha, una por línea con su calidad, idiomas, imagen, sonido y tamaño. La que se mira se abre con todos sus datos.
 */
@Composable
internal fun SourcesScreen(
    title: String,
    subtitle: String?,
    sources: Load<SourcesState>?,
    hint: String,
    trying: String?,
    broken: BrokenSources,
    spanishOnly: Boolean,
    onSpanishOnly: (Boolean) -> Unit,
    forDownload: Boolean,
    onPick: (DesktopSource) -> Unit,
    onClose: () -> Unit,
) {
    androidx.compose.runtime.DisposableEffect(Unit) { BackChrome.hidden = true; onDispose { BackChrome.hidden = false } }
    val state = (sources as? Load.Ok)?.value
    val all = state?.sources.orEmpty().filterNot { broken.isBroken(it.title) }.filter { !spanishOnly || it.spanish }
    var finder by remember { mutableStateOf(ALL) }
    var cachedOnly by remember { mutableStateOf(false) }
    val sections = all.groupBy { it.section }
    val names = (sections.keys + state?.pending.orEmpty() + state?.unavailable?.keys.orEmpty()).distinct()
    if (finder != ALL && finder !in names) finder = ALL
    val listed = (if (finder == ALL) all.distinctBy { it.stream?.infoHash?.lowercase() ?: it.url } else sections[finder].orEmpty()).filter { !cachedOnly || it.cached }
    val recommended = if (forDownload) DownloadManager.recommend(all, Long.MAX_VALUE) else all.firstOrNull { it.cached } ?: all.firstOrNull()
    Row(
        Modifier.fillMaxSize().background(BambiColors.Background)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
            .padding(start = 48.dp, end = 48.dp, top = 34.dp),
    ) {
        Column(Modifier.width(290.dp).fillMaxHeight()) {
            Row(
                Modifier.clip(BambiShapes.Pill).clickable(onClick = onClose).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Text("←  Volver a la ficha", color = BambiColors.Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            Column(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 16.dp)) {
                if (forDownload) Text("Elegir qué descargar", color = Color.White.copy(alpha = 0.78f), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(title, color = Color.White, fontSize = 27.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, color = BambiColors.Muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)) }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
                item(key = ALL) { FinderItem("Todas", all.distinctBy { it.stream?.infoHash?.lowercase() ?: it.url }.size.toString(), finder == ALL, false) { finder = ALL } }
                items(names, key = { it }) { name ->
                    val count = sections[name]?.size ?: 0
                    FinderItem(name, if (count > 0) "$count" else if (name in state?.pending.orEmpty()) "…" else "0", finder == name, count == 0) { finder = name }
                }
                item(key = "options") {
                    Column(Modifier.padding(top = 12.dp)) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.14f)))
                        Spacer(Modifier.height(8.dp))
                        OptionSwitch("Solo en español", spanishOnly) { onSpanishOnly(!spanishOnly) }
                        OptionSwitch("Solo al instante", cachedOnly) { cachedOnly = !cachedOnly }
                    }
                }
            }
            Text(
                if (forDownload) "Se guarda en este PC. Las que llevan el rayo empiezan ya." else "Clic derecho en una fuente para descartarla",
                color = BambiColors.Muted, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 26.dp),
            )
        }
        Spacer(Modifier.width(44.dp))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            when {
                sources is Load.Failed -> Message(sources.message)
                listed.isEmpty() -> Message(
                    when {
                        finder != ALL && state?.unavailable?.get(finder) != null -> state.unavailable.getValue(finder)
                        sources == null || sources == Load.Loading || state?.pending?.isNotEmpty() == true -> hint
                        spanishOnly -> "No hay fuentes en español. Quita «Solo en español» para ver las demás."
                        cachedOnly -> "Ninguna está lista al instante."
                        else -> "No hay fuentes para esto."
                    },
                )
                else -> {
                    val first = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                    LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val ordered = if (finder == ALL && recommended != null) listOf(recommended) + listed.filter { it !== recommended && it.url != recommended.url } else listed
                        items(ordered, key = { "$finder:${it.section}:${it.url}:${it.title}" }) { source ->
                            ContextMenuArea(items = { listOf(ContextMenuItem("Descartar esta fuente") { broken.discard(source.title) }) }) {
                                SourceLine(
                                    source,
                                    notice = if (finder == ALL && source === recommended) (if (forDownload) "Recomendada para descargar" else "Se pone al pulsar Reproducir") else null,
                                    modifier = if (source === ordered.first()) Modifier.focusRequester(first) else Modifier,
                                ) { onPick(source) }
                            }
                        }
                    }
                }
            }
            trying?.let {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp).background(BambiColors.SurfaceHigh, BambiShapes.Pill).padding(horizontal = 22.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), color = BambiColors.Accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(it, color = Color.White, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun Message(text: String) = Text(text, color = BambiColors.Muted, fontSize = 17.sp, lineHeight = 24.sp, modifier = Modifier.padding(start = 20.dp, top = 12.dp))

@Composable
private fun MenuRow(selected: Boolean, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.(Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hot = interaction.collectIsHoveredAsState().value || (interaction.collectIsFocusedAsState().value && InputMode.keyboard)
    val bar = BambiColors.Accent
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = if (hot) 0.1f else 0f))
            .drawBehind { if (selected) drawRect(bar, size = Size(4.dp.toPx(), size.height)) }
            .hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content(hot) }
}

@Composable
private fun FinderItem(name: String, count: String, selected: Boolean, dimmed: Boolean, onClick: () -> Unit) = MenuRow(selected, onClick) { hot ->
    val ink = Color.White.copy(alpha = if (hot || selected) 1f else if (dimmed) 0.38f else 0.7f)
    Text(name, color = ink, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    Text(count, color = ink.copy(alpha = ink.alpha * 0.7f), fontSize = 13.sp)
}

@Composable
private fun OptionSwitch(text: String, on: Boolean, onClick: () -> Unit) = MenuRow(false, onClick) { hot ->
    Text(text, color = Color.White.copy(alpha = if (hot) 1f else 0.75f), fontSize = 15.sp, modifier = Modifier.weight(1f))
    BambiSwitch(on) { onClick() }
}

/** Una fuente en una línea; al pasar por encima se abre: nombre completo del archivo, de dónde viene y sus seeds. */
@Composable
private fun SourceLine(source: DesktopSource, notice: String?, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hot = interaction.collectIsHoveredAsState().value || (interaction.collectIsFocusedAsState().value && InputMode.keyboard)
    val open = hot || notice != null
    val accent = BambiColors.Accent
    Row(
        modifier.fillMaxWidth().clip(BambiShapes.Poster)
            .background(Color.White.copy(alpha = if (hot) 0.12f else if (notice != null) 0.06f else 0f))
            .drawBehind { if (hot) drawRect(accent, size = Size(5.dp.toPx(), size.height)) }
            .hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .animateContentSize()
            .padding(horizontal = 20.dp, vertical = if (open) 14.dp else 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(source.shortQuality, color = Color.White, fontSize = if (open) 26.sp else 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(92.dp))
        Column(Modifier.weight(1f)) {
            notice?.let { Text(it, color = Color(0xFFFF6A72), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp)) }
            val languages = source.languageLabel
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(languages ?: "Idioma sin indicar", color = Color.White.copy(alpha = if (languages != null) 1f else 0.6f), fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                source.traits.forEach {
                    Text(it, color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(3.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
                }
            }
            if (open) {
                Text(source.title.lineSequence().first(), color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(
                    listOfNotNull(source.section.takeIf { it.isNotBlank() }, source.stream?.seeders?.takeIf { it > 0 }?.let { "$it seeds" }).joinToString(" · "),
                    color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        if (source.sizeBytes > 0) Text((if (source.stream?.seasonPack == true) "≈ " else "") + sizeLabel(source.sizeBytes), color = Color.White.copy(alpha = if (open) 1f else 0.7f), fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
        Box(Modifier.width(28.dp).height(24.dp), contentAlignment = Alignment.CenterEnd) {
            if (source.cached) Icon(AppIcons.Bolt, contentDescription = "Al instante", tint = BambiColors.Cached, modifier = Modifier.size(18.dp))
        }
    }
}

internal val DesktopSource.shortQuality: String
    get() = if (quality == Quality.UNKNOWN) "–" else quality.label.removeSuffix("p")

/** «ES/EN/FR +4», con el español siempre delante. */
internal val DesktopSource.languageLabel: String?
    get() {
        val list = stream?.languages.orEmpty().sortedBy { listOf("ES", "LAT").indexOf(it).takeIf { i -> i >= 0 } ?: 2 }
        if (list.isEmpty()) return if (spanish) "ES" else null
        return list.take(4).joinToString("/") + if (list.size > 4) " +${list.size - 4}" else ""
    }

/** Imagen, sonido y códec, en el orden en que importan al elegir. */
internal val DesktopSource.traits: List<String>
    get() = stream?.let { s ->
        listOfNotNull(s.hdrType.takeIf { it != HdrType.SDR }?.label, s.audioCodecs.minByOrNull { it.ordinal }?.label, s.videoCodec?.label)
    } ?: sourceBadges(this).drop(1)
