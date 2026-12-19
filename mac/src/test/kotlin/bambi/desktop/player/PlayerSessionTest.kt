package bambi.desktop.player

import com.shieldstream.tv.strings.DesktopTexts
import bambi.desktop.engine.EngineState
import com.shieldstream.tv.domain.*
import com.shieldstream.tv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerSessionTest {
    private val min = 60_000L

    private class Rig(
        scope: CoroutineScope,
        val sources: List<StreamSource>,
        results: Map<String, ResolveState> = emptyMap(),
        manualPick: Boolean = false,
        fromStart: Boolean = false,
        media: PlaybackMedia? = PlaybackMedia(MediaType.TV, "tt1", "Serie", null, 2020, 1, 1),
        next: NextEpisode? = null,
        segments: SkipSegments = SkipSegments.NONE,
        options: PlayerOptions = PlayerOptions(),
        val progress: FakeProgress = FakeProgress(),
        val memory: FakeMemory = FakeMemory(),
    ) {
        val engine = FakeEngine()
        val trakt = FakeTrakt()
        val holder = SelectedContentHolder()
        val session: PlayerSession

        init {
            holder.playQueue(sources, "Serie 1x01", "key1", fromStart, media, next, manualPick = manualPick)
            session = PlayerSession(
                engineFactory = { engine },
                resolve = { s -> flowOf(results[s.id] ?: ResolveState.Ready("u-${s.id}")) },
                holder = holder, watchProgress = progress, trakt = trakt, skipSegments = FakeSegments(segments),
                trackMemory = memory, texts = DesktopTexts(), options = options, scope = scope,
            )
        }
    }

    private fun TestScope.rig(vararg ids: String, build: (CoroutineScope, List<StreamSource>) -> Rig = { sc, s -> Rig(sc, s) }): Rig =
        build(backgroundScope, ids.map { source(it) })

    private fun failed() = ResolveState.Failed("no va")

    @Test fun resumes_at_saved_position() = runTest {
        val p = FakeProgress().also { it.map["key1"] = WatchProgress(600_000, 3_600_000, 0) }
        val r = Rig(backgroundScope, listOf(source("a")), progress = p)
        r.session.start(); runCurrent()
        assertEquals(600_000, r.engine.loads.single().startMs)
        assertEquals("u-a", r.engine.loads.single().url)
        assertEquals(PlayerUi.Playing, r.session.ui.value)
    }

    @Test fun from_start_ignores_saved_position() = runTest {
        val p = FakeProgress().also { it.map["key1"] = WatchProgress(600_000, 3_600_000, 0) }
        val r = Rig(backgroundScope, listOf(source("a")), fromStart = true, progress = p)
        r.session.start(); runCurrent()
        assertEquals(0, r.engine.loads.single().startMs)
    }

    @Test fun saves_every_ten_seconds() = runTest {
        val r = rig("a"); r.session.start(); runCurrent()
        r.engine.playing(5_000, 60 * min); runCurrent()
        advanceTimeBy(10_001); runCurrent()
        assertEquals(1, r.progress.saves.size)
        r.engine.playing(20_000, 60 * min); runCurrent()
        advanceTimeBy(10_000); runCurrent()
        assertEquals(listOf<Any?>("key1", 20_000L, 60 * min, "a"), r.progress.saves.last())
        assertEquals(2, r.progress.saves.size)
    }

    @Test fun failed_source_tries_next() = runTest {
        val r = Rig(backgroundScope, listOf(source("a"), source("b")), results = mapOf("a" to failed()))
        r.session.start(); runCurrent()
        assertEquals("u-b", r.engine.loads.single().url)
        assertEquals(PlayerUi.Playing, r.session.ui.value)
        assertNotNull(r.session.notice.value)
    }

    @Test fun manual_pick_failure_returns_to_sources() = runTest {
        val r = Rig(backgroundScope, listOf(source("a")), results = mapOf("a" to failed()), manualPick = true)
        val back = mutableListOf<Unit>()
        backgroundScope.launch { r.session.backToSources.collect { back += it } }
        runCurrent()
        r.session.start(); runCurrent()
        assertEquals(1, back.size)
        assertNotNull(r.holder.consumePickedSourceFailure())
        assertTrue(r.session.ui.value !is PlayerUi.Error)
    }

    @Test fun missing_spanish_audio_switches_source() = runTest {
        val r = Rig(backgroundScope, listOf(source("a", "Serie.Castellano.1080p"), source("b", "Serie.Castellano.720p")),
            options = PlayerOptions(spanishFirst = true))
        r.session.start(); runCurrent()
        assertEquals(listOf("es", "spa"), r.engine.loads[0].langs)
        r.engine.playing(0, 40 * min, listOf(audio(1, "eng", true))); runCurrent()
        assertEquals(listOf("u-a", "u-b"), r.engine.loads.map { it.url })
        // El audio español de la segunda se acepta y no se vuelve a cambiar.
        r.engine.playing(0, 40 * min, listOf(audio(1, "spa", true))); runCurrent()
        assertEquals(2, r.engine.loads.size)
    }

    @Test fun error_slate_switches_source() = runTest {
        val r = Rig(backgroundScope, listOf(source("a", sizeBytes = 200_000_000, resolveUrl = "http://x"), source("b")))
        r.session.start(); runCurrent()
        r.engine.playing(0, 2 * min); runCurrent()
        assertEquals(listOf("u-a", "u-b"), r.engine.loads.map { it.url })
    }

    @Test fun intro_is_auto_skipped_once() = runTest {
        val seg = SkipSegments(intro = TimeRange(10_000, 90_000))
        val r = Rig(backgroundScope, listOf(source("a")), segments = seg, options = PlayerOptions(autoSkipIntro = true))
        r.session.start(); runCurrent()
        r.engine.playing(20_000, 40 * min); runCurrent()
        assertEquals(listOf(90_000L), r.engine.seeks)
        r.engine.playing(30_000, 40 * min); runCurrent() // vuelve atrás a propósito
        assertEquals(listOf(90_000L), r.engine.seeks)
    }

    private val next = NextEpisode("tt1", 1, 2, "Serie 1x02")
    private val outro = SkipSegments(outro = TimeRange(2_000_000, 2_400_000))

    @Test fun next_up_counts_down_and_advances() = runTest {
        val r = Rig(backgroundScope, listOf(source("a")), next = next, segments = outro)
        val went = mutableListOf<Unit>()
        backgroundScope.launch { r.session.goNext.collect { went += it } }
        runCurrent()
        r.session.start(); runCurrent()
        r.engine.playing(1_990_000, 2_410_000); runCurrent()
        assertEquals(NextUpUi.Hidden, r.session.nextUp.value)
        r.engine.playing(2_000_000, 2_410_000); runCurrent()
        assertEquals(NextUpUi.Showing("Serie 1x02", 10), r.session.nextUp.value)
        r.engine.playing(2_004_000, 2_410_000); runCurrent()
        assertEquals(6, (r.session.nextUp.value as NextUpUi.Showing).secondsLeft)
        r.engine.playing(2_010_000, 2_410_000); runCurrent()
        assertEquals(1, went.size)
        assertEquals(next, r.holder.consumeNextRequest())
        assertTrue(r.progress.map["key1"]!!.isWatched)
        assertEquals(ScrobbleAction.STOP, r.trakt.scrobbles.last().third)
    }

    @Test fun dismissed_next_up_does_not_advance() = runTest {
        val r = Rig(backgroundScope, listOf(source("a")), next = next, segments = outro)
        val went = mutableListOf<Unit>()
        backgroundScope.launch { r.session.goNext.collect { went += it } }
        runCurrent()
        r.session.start(); runCurrent()
        r.engine.playing(2_000_000, 2_410_000); runCurrent()
        r.session.dismissNextUp(); runCurrent()
        r.engine.playing(2_011_000, 2_410_000); runCurrent()
        assertEquals(0, went.size)
        assertEquals(NextUpUi.Hidden, r.session.nextUp.value)
        // Al terminar el vídeo tampoco salta si se descartó.
        r.engine.set { copy(ended = true) }; runCurrent()
        assertEquals(0, went.size)
    }

    @Test fun end_marks_watched_and_scrobbles_stop() = runTest {
        val r = Rig(backgroundScope, listOf(source("a")))
        r.session.start(); runCurrent()
        r.engine.playing(40 * min - 500, 40 * min); runCurrent()
        r.engine.set { copy(ended = true, positionMs = 40 * min) }; runCurrent()
        assertTrue(r.progress.map["key1"]!!.isWatched)
        assertEquals(Triple("key1", 1f, ScrobbleAction.STOP), r.trakt.scrobbles.last())
    }

    @Test fun remembered_audio_is_applied() = runTest {
        val m = FakeMemory().also { it.audioMap["tt1"] = "es" }
        val r = Rig(backgroundScope, listOf(source("a")), memory = m)
        r.session.start(); runCurrent()
        r.engine.playing(0, 40 * min, listOf(audio(1, "eng", true), audio(2, "es-ES"))); runCurrent()
        assertEquals(listOf<Pair<bambi.desktop.engine.TrackKind, Int?>>(bambi.desktop.engine.TrackKind.AUDIO to 2), r.engine.selected)
        r.engine.playing(1_000, 40 * min, listOf(audio(1, "eng", true), audio(2, "es-ES"))); runCurrent()
        assertEquals(1, r.engine.selected.size) // solo una vez
    }

    @Test fun drop_mid_playback_retries_once_at_same_position() = runTest {
        val r = rig("a"); r.session.start(); runCurrent()
        r.engine.playing(300_000, 40 * min); runCurrent()
        r.engine.set { copy(error = "enlace cortado") }; runCurrent()
        assertEquals(2, r.engine.loads.size)
        assertEquals(FakeEngine.Load("u-a", 300_000, emptyList()), r.engine.loads[1])
        assertTrue(r.session.ui.value !is PlayerUi.Error)
        r.engine.set { copy(error = "otra vez") }; runCurrent()
        assertEquals(2, r.engine.loads.size)
        val e = r.session.ui.value as PlayerUi.Error
        assertEquals("otra vez", e.detail)
        assertTrue("otra vez" !in e.message && e.message.isNotBlank())
    }

    @Test fun early_end_is_a_drop_not_a_finished_episode() = runTest {
        val r = rig("a"); r.session.start(); runCurrent()
        r.engine.playing(12 * min, 40 * min); runCurrent()
        r.engine.set { copy(ended = true) }; runCurrent()
        assertEquals(FakeEngine.Load("u-a", 12 * min, emptyList()), r.engine.loads.last())
        assertEquals(2, r.engine.loads.size)
        assertTrue(!r.progress.map["key1"]!!.isWatched)
        assertTrue(r.trakt.scrobbles.none { it.third == ScrobbleAction.STOP })
        // El archivo está cortado ahí: vuelve a sonar un instante y se corta otra vez en el mismo sitio.
        r.engine.playing(12 * min + 500, 40 * min); runCurrent()
        r.engine.set { copy(ended = true) }; runCurrent()
        assertEquals(2, r.engine.loads.size)
        assertTrue(r.session.ui.value is PlayerUi.Error)
        assertTrue(!r.progress.map["key1"]!!.isWatched)
    }

    @Test fun missing_mpv_shows_an_error_instead_of_crashing() = runTest {
        val holder = SelectedContentHolder().also { it.playQueue(listOf(source("a")), "Serie 1x01", "key1", false, null, null, manualPick = true) }
        var resolved = 0
        val session = PlayerSession(
            engineFactory = { throw java.util.concurrent.ExecutionException(IllegalStateException("sin libmpv")) },
            resolve = { resolved++; flowOf(ResolveState.Ready("u")) },
            holder = holder, watchProgress = FakeProgress(), trakt = FakeTrakt(), skipSegments = FakeSegments(),
            trackMemory = FakeMemory(), texts = DesktopTexts(), options = PlayerOptions(), scope = backgroundScope,
        )
        session.start(); runCurrent()
        val e = session.ui.value as PlayerUi.Error
        assertTrue("brew install mpv" in e.message)
        assertEquals("sin libmpv", e.detail)
        assertEquals(0, resolved)
        session.close()
    }

    @Test fun castilian_wins_over_latin_in_dual_spanish_files() = runTest {
        val r = Rig(backgroundScope, listOf(source("a")), options = PlayerOptions(spanishFirst = true))
        r.session.start(); runCurrent()
        r.engine.playing(0, 40 * min, listOf(audio(1, "spa", true, "Latino"), audio(2, "spa", title = "Castellano"))); runCurrent()
        assertEquals(bambi.desktop.engine.TrackKind.AUDIO to 2, r.engine.selected.last())
    }

    @Test fun castilian_never_overrides_a_remembered_track() = runTest {
        val m = FakeMemory().also { it.audioMap["tt1"] = "eng" }
        val r = Rig(backgroundScope, listOf(source("a")), options = PlayerOptions(spanishFirst = true), memory = m)
        r.session.start(); runCurrent()
        r.engine.playing(0, 40 * min, listOf(audio(1, "spa", true, "Latino"), audio(2, "spa", title = "Castellano"), audio(3, "eng"))); runCurrent()
        assertTrue(r.engine.selected.none { it.second == 2 })
    }

    @Test fun series_remember_the_source_for_the_next_episode() = runTest {
        val r = rig("a"); r.session.start(); runCurrent()
        assertEquals(com.shieldstream.tv.model.SourceMemory.signature(r.sources[0]), r.memory.sources["tt1"])
    }

    @Test fun audio_effects_go_to_the_engine() = runTest {
        val opts = PlayerOptions(voiceBoost = 1, equalizer = com.shieldstream.tv.model.EqualizerPreset.NIGHT)
        val r = Rig(backgroundScope, listOf(source("a")), options = opts)
        r.session.start(); runCurrent()
        assertEquals(AudioFilters.build(1, com.shieldstream.tv.model.EqualizerPreset.NIGHT), r.engine.audioFilters.last())
        val plain = Rig(backgroundScope, listOf(source("a")))
        plain.session.start(); runCurrent()
        assertTrue(plain.engine.audioFilters.all { it.isEmpty() })
    }

    @Test fun close_saves_position_and_scrobbles_pause() = runTest {
        val r = rig("a"); r.session.start(); runCurrent()
        r.engine.playing(900_000, 40 * min); runCurrent()
        r.session.close()
        assertEquals(listOf<Any?>("key1", 900_000L, 40 * min, "a"), r.progress.saves.last())
        assertEquals(ScrobbleAction.PAUSE, r.trakt.scrobbles.last().third)
        assertTrue(r.engine.closed)
    }

    @Test fun queue_gives_up_after_eight_failed_sources() = runTest {
        val ids = (1..10).map { "s$it" }
        val r = Rig(backgroundScope, ids.map { source(it) }, results = ids.associateWith { failed() })
        r.session.start(); runCurrent()
        assertTrue(r.session.ui.value is PlayerUi.Error)
        assertEquals(0, r.engine.loads.size)
    }

    @Test fun trakt_flush_waits_until_idle_but_at_most_two_seconds() = runBlocking {
        var busy = 3
        val t0 = System.nanoTime()
        awaitIdle(limitMs = 2_000, pollMs = 20) { busy-- > 0 }
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 500)
        val t1 = System.nanoTime()
        awaitIdle(limitMs = 300, pollMs = 20) { true }
        assertTrue((System.nanoTime() - t1) / 1_000_000 in 250..900)
    }
}
