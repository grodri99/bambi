package bambi.desktop.player

import com.shieldstream.tv.domain.SubtitleRepository
import com.shieldstream.tv.model.*
import com.shieldstream.tv.strings.DesktopTexts
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import java.io.File
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleSessionTest {
    private val media = PlaybackMedia(MediaType.TV, "tt1", "Serie", null, 2020, 1, 1)
    private fun item(id: String, lang: String = "es") = ExternalSubtitle("os", id, "Serie.1x01.$id", lang, false, "http://x/$id")

    private class Repo : SubtitleRepository {
        val queries = mutableListOf<SubtitleQuery>()
        var results = listOf<ExternalSubtitle>()
        var failDownload = false
        override suspend fun search(query: SubtitleQuery): List<ExternalSubtitle> { queries += query; return results.filter { it.language == query.language } }
        override suspend fun download(subtitle: ExternalSubtitle, query: SubtitleQuery): SubtitleFile {
            if (failDownload) error("sin red")
            return SubtitleFile("/tmp/${subtitle.id}.srt", "application/x-subrip", subtitle.language, "Español · ${subtitle.id}")
        }
    }

    private class Rig(scope: CoroutineScope, val repo: Repo = Repo(), media: PlaybackMedia?) {
        val engine = FakeEngine()
        val saved = mutableListOf<SubtitleAppearance>()
        val session = SubtitleSession(scope, repo, engine, DesktopTexts(), { media }, { "ep1.mkv" }, SubtitleAppearance()) { saved += it }
    }

    private fun TestScope.rig() = Rig(backgroundScope, media = media)

    @Test fun search_lists_results_for_language() = runTest {
        val r = rig(); r.repo.results = listOf(item("a"), item("b"), item("c", "en"))
        r.session.search("es"); runCurrent()
        val s = r.session.state.value as SubtitleState.Results
        assertEquals("es", s.language)
        assertEquals(listOf("a", "b"), s.items.map { it.id })
        assertEquals("es", r.repo.queries.single().language)
        assertEquals("ep1.mkv", r.repo.queries.single().fileName)
    }

    @Test fun download_adds_and_selects_track() = runTest {
        val r = rig()
        r.session.download(item("a")); runCurrent()
        assertEquals(listOf(File("/tmp/a.srt")), r.engine.subtitles)
        assertEquals(SubtitleState.Attached("Español · a"), r.session.state.value)
    }

    @Test fun failed_download_keeps_current_subtitle() = runTest {
        val r = rig()
        r.session.download(item("a")); runCurrent()
        r.repo.failDownload = true
        r.session.download(item("b")); runCurrent()
        assertEquals(1, r.engine.subtitles.size)
        assertEquals(SubtitleState.Attached("Español · a"), r.session.state.value)
        assertNotNull(r.session.notice.value)
    }

    @Test fun offset_moves_in_250_ms_steps() = runTest {
        val r = rig()
        r.session.download(item("a")); runCurrent()
        r.session.later(); r.session.later(); r.session.earlier(); runCurrent()
        assertEquals(listOf(250L, 500L, 250L), r.engine.delays)
        assertEquals(250L, r.session.offsetMs.value)
    }

    @Test fun new_source_resets_offset() = runTest {
        val r = rig()
        r.session.download(item("a")); runCurrent()
        r.session.later()
        r.session.onNewSource(); runCurrent()
        assertEquals(0L, r.session.offsetMs.value)
        assertEquals(0L, r.engine.delays.last())
        assertEquals(SubtitleState.Idle, r.session.state.value)
    }

    @Test fun appearance_settings_reach_engine() = runTest {
        val r = rig()
        val a = SubtitleAppearance(sizePercent = 150, textColor = SubtitleColor.YELLOW, outlineColor = SubtitleColor.WHITE)
        r.session.setAppearance(a)
        assertEquals(a, r.engine.styles.last())
        assertEquals(listOf(a), r.saved)
        assertEquals(a, r.session.appearance.value)
    }
}
