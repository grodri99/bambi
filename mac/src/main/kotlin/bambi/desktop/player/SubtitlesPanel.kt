package bambi.desktop.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.*
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import java.util.Locale

@Composable
private fun colorName(c: SubtitleColor) = localizedStringResource(
    when (c) {
        SubtitleColor.WHITE -> StringsR.string.subtitle_color_white
        SubtitleColor.YELLOW -> StringsR.string.subtitle_color_yellow
        SubtitleColor.GREEN -> StringsR.string.subtitle_color_green
        SubtitleColor.CYAN -> StringsR.string.subtitle_color_cyan
        SubtitleColor.RED -> StringsR.string.subtitle_color_red
        SubtitleColor.BLACK -> StringsR.string.subtitle_color_black
        SubtitleColor.TRANSPARENT -> StringsR.string.subtitle_color_transparent
        SubtitleColor.SHADE -> StringsR.string.subtitle_color_shade
    },
)

private fun seconds(ms: Long) = String.format(Locale.ROOT, "%.2f", kotlin.math.abs(ms) / 1000.0).replace('.', ',')

/** Subtítulos externos: búsqueda por idioma, descarga, desfase manual y apariencia. */
@Composable
fun SubtitlesPanel(subs: SubtitleSession) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val state by subs.state.collectAsState()
    val offset by subs.offsetMs.collectAsState()
    val look by subs.appearance.collectAsState()
    SidePanel(localizedStringResource(StringsR.string.player_external_subtitles), "subtitles_panel") {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            PanelHeader(localizedStringResource(StringsR.string.player_language))
            SubtitleLanguages.all.forEachIndexed { i, code ->
                val name = Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { it.uppercase() }
                val current = (state as? SubtitleState.Results)?.language == code || (state as? SubtitleState.Searching)?.language == code
                PanelRow(name, current, { subs.search(code) }, if (i == 0) Modifier.focusRequester(first) else Modifier)
            }
            when (val s = state) {
                is SubtitleState.Searching -> Note(localizedStringResource(StringsR.string.player_searching_language, s.language))
                is SubtitleState.Results -> {
                    if (s.items.isEmpty()) Note(localizedStringResource(StringsR.string.player_no_language_subtitles, s.language))
                    s.items.take(30).forEach { item ->
                        PanelRow(
                            item.release, false, { subs.download(item) },
                            detail = listOfNotNull(item.provider, localizedStringResource(StringsR.string.player_sdh).takeIf { item.hearingImpaired }).joinToString(" · "),
                        )
                    }
                }
                is SubtitleState.Downloading -> Note(localizedStringResource(StringsR.string.player_downloading_and_loading_into_the_video))
                is SubtitleState.Attached -> Note(localizedStringResource(StringsR.string.player_subtitles_attached, s.label))
                is SubtitleState.Error -> Note(s.message)
                SubtitleState.Idle -> Unit
            }
            PanelHeader(localizedStringResource(StringsR.string.desktop_player_sync))
            PanelRow(localizedStringResource(StringsR.string.player_subtitle_offset_earlier, seconds(SubtitleSession.OFFSET_STEP_MS)), false, subs::earlier)
            PanelRow(localizedStringResource(StringsR.string.player_subtitle_offset_later, seconds(SubtitleSession.OFFSET_STEP_MS)), false, subs::later,
                detail = (if (offset > 0) "+" else if (offset < 0) "−" else "") + seconds(offset) + " s")
            PanelHeader(localizedStringResource(StringsR.string.subtitle_appearance))
            PanelRow(localizedStringResource(StringsR.string.subtitle_size), false, {
                subs.setAppearance(look.copy(sizePercent = if (look.sizePercent >= SubtitleAppearance.MAX_SIZE) SubtitleAppearance.MIN_SIZE else look.sizePercent + SubtitleAppearance.SIZE_STEP))
            }, detail = localizedStringResource(StringsR.string.subtitle_size_value, look.sizePercent))
            PanelRow(localizedStringResource(StringsR.string.subtitle_text_color), false, {
                subs.setAppearance(look.copy(textColor = look.textColor.cycle(SubtitleAppearance.textColors, 1)))
            }, detail = colorName(look.textColor))
            PanelRow(localizedStringResource(StringsR.string.subtitle_outline_color), false, {
                subs.setAppearance(look.copy(outlineColor = look.outlineColor.cycle(SubtitleAppearance.outlineColors, 1)))
            }, detail = colorName(look.outlineColor))
            PanelRow(localizedStringResource(StringsR.string.subtitle_background_color), false, {
                subs.setAppearance(look.copy(backgroundColor = look.backgroundColor.cycle(SubtitleAppearance.backgroundColors, 1)))
            }, detail = colorName(look.backgroundColor))
            PanelRow(localizedStringResource(StringsR.string.subtitle_edge), false, {
                subs.setAppearance(look.copy(edge = if (look.edge == SubtitleEdge.OUTLINE) SubtitleEdge.SHADOW else SubtitleEdge.OUTLINE))
            }, detail = localizedStringResource(if (look.edge == SubtitleEdge.OUTLINE) StringsR.string.subtitle_edge_outline else StringsR.string.subtitle_edge_shadow))
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
}
