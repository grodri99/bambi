package bambi.desktop.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import bambi.desktop.engine.Mpv
import bambi.desktop.testing.DemoHarness
import com.shieldstream.tv.domain.EpisodeTarget
import com.shieldstream.tv.model.*
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import org.jetbrains.skia.Image as SkImage

/**
 * Recorrido real con mpv: ficha → fuentes → reproductor → siguiente episodio → volver → reanudar.
 * Solo corre con -Pcaptures=<carpeta> -PdevMedia=<carpeta con ep1.mkv y ep2.mkv>; guarda PNG del reproductor.
 */
@OptIn(ExperimentalTestApi::class)
class PlayerE2ETest {
    private val out = System.getProperty("bambi.captures")?.let(::File)
    private val media = System.getProperty("bambi.devMedia")

    private fun ComposeUiTest.snap(name: String, settleMs: Long = 800) {
        waitForIdle(); Thread.sleep(settleMs); waitForIdle()
        val dir = out ?: return
        dir.mkdirs()
        File(dir, "$name.png").writeBytes(SkImage.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    private fun ComposeUiTest.until(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) {
            check(System.currentTimeMillis() < end) { "no llegó: $what" }
            waitForIdle(); Thread.sleep(150)
        }
    }

    /** Los clics que navegan deben ejecutarse en el hilo principal de la UI. */
    private fun ComposeUiTest.clickOnUi(node: () -> SemanticsNodeInteraction) {
        node().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    }

    private fun ComposeUiTest.session() = ActivePlayer.session!!
    private fun ComposeUiTest.pos() = session().engine.state.value.positionMs

    @Test fun details_to_player_next_episode_and_resume() {
        assumeTrue(out != null && media != null && Mpv.available())
        DemoHarness.run(DemoHarness.demoKeys, 1280, 720) { nav, graph ->
            val holder = graph.selectedContent()
            val item = runBlocking { graph.catalog().getItem(MediaType.TV, "20")!! }
            holder.selectItem(item, EpisodeTarget(1, 1))
            runOnUiThread { nav.navigate("details") }
            until("ficha") { onAllNodesWithText("Fuentes").fetchSemanticsNodes().isNotEmpty() }
            clickOnUi { onNodeWithText("Fuentes") }
            until("lista de fuentes") { onAllNodesWithText("Cartas.1080p", substring = true).fetchSemanticsNodes().isNotEmpty() }
            snap("p0-fuentes")
            clickOnUi { onAllNodesWithText("Cartas.1080p", substring = true).onFirst() }
            until("reproduciendo ep1") { ActivePlayer.session?.engine?.state?.value?.let { it.ready && it.positionMs > 1500 } == true }
            onRoot().performMouseInput { moveTo(Offset(300f, 300f)) }
            snap("p1-controles")
            // Miniaturas: con el ratón en la barra el vídeo sigue; con las flechas se elige el punto e Intro salta.
            onNodeWithTag("seekbar").performMouseInput { moveTo(Offset(width * 0.6f, height / 2f)) }
            until("miniatura del ratón") { onAllNodesWithTag("seek_image").fetchSemanticsNodes().isNotEmpty() }
            snap("p10-raton-en-la-barra")
            check(!session().engine.state.value.paused)
            onRoot().performMouseInput { moveTo(Offset(300f, 300f)) }
            onNodeWithTag("player_root").performKeyInput { repeat(6) { pressKey(Key.DirectionRight) } }
            until("tira de miniaturas") { onAllNodesWithTag("seek_image").fetchSemanticsNodes().size == 5 }
            snap("p11-flechas")
            onNodeWithTag("player_root").performKeyInput { pressKey(Key.Enter) }
            until("salta a donde se eligió") { session().engine.state.value.let { !it.paused && it.positionMs in 60_000..80_000 } }
            onNodeWithTag("open_tracks").performClick()
            snap("p2-pistas")
            // Subtítulos externos: buscar, descargar el primero y ver la pista nueva en el motor.
            clickOnUi { onNodeWithText("Buscar en OpenSubtitles", substring = true) }
            until("panel de subtítulos") { onAllNodesWithTag("subtitles_panel").fetchSemanticsNodes().isNotEmpty() }
            clickOnUi { onNodeWithText("Español") }
            until("resultados") { onAllNodesWithText("Cartas.al.Mar.S01E01.WEB").fetchSemanticsNodes().isNotEmpty() }
            clickOnUi { onNodeWithText("Cartas.al.Mar.S01E01.WEB") }
            until("subtítulo externo cargado") { session().engine.state.value.tracks.count { it.kind == bambi.desktop.engine.TrackKind.SUBTITLE } >= 2 }
            snap("p3-subtitulos")
            onNodeWithTag("player_root").performKeyInput { pressKey(Key.Escape) }
            // En pausa: qué se está viendo; y el panel para seguir en otra tele.
            session().togglePause()
            until("en pausa") { session().engine.state.value.paused }
            waitForIdle(); mainClock.advanceTimeBy(1_200) // sin fotogramas nuevos el reloj de Compose no corre solo
            until("datos en pausa") { onAllNodesWithTag("pause_info").fetchSemanticsNodes().isNotEmpty() }
            onRoot().performMouseInput { moveTo(Offset(310f, 310f)) }
            snap("p7-pausa")
            onNodeWithTag("open_playback").performClick()
            waitForIdle()
            snap("p8-reproduccion")
            onNodeWithTag("open_handoff").performScrollTo().performClick()
            until("panel de otra tele") { onAllNodesWithText("Pasar a otra tele").fetchSemanticsNodes().isNotEmpty() }
            waitForIdle(); Thread.sleep(600); mainClock.advanceTimeBy(500); waitForIdle()
            out?.let { File(it, "p9-otra-tele.png").writeBytes(SkImage.makeFromBitmap(onAllNodes(isRoot()).onLast().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes) }
            onNode(isFocused() and hasAnyAncestor(isDialog())).performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            check(ActivePlayer.session != null) { "Esc en el panel ha sacado del vídeo" }
            session().togglePause()
            // Se salta cerca del final para ver la tarjeta del siguiente episodio y que pase solo.
            val s1 = session()
            s1.seekTo(s1.engine.state.value.durationMs - 14_000)
            until("tarjeta siguiente") { s1.nextUp.value is NextUpUi.Showing }
            onRoot().performMouseInput { moveTo(Offset(320f, 320f)) }
            snap("p4-siguiente")
            until("ep2 en marcha", 60_000) { ActivePlayer.session.let { it != null && it !== s1 && it.engine.state.value.positionMs > 1500 } }
            check(holder.playback.value!!.label.contains("2")) { holder.playback.value!!.label }
            val s2 = session()
            s2.seekTo(100_000)
            until("ep2 en 100 s") { s2.engine.state.value.positionMs in 100_000..110_000 }
            // Volver: la ficha, y de ahí a abrirlo otra vez para comprobar la reanudación.
            runOnUiThread { nav.popBackStack() }
            until("sin reproductor") { ActivePlayer.session == null }
            clickOnUi { onAllNodesWithText("Fuentes").onFirst() }
            until("lista otra vez") { onAllNodesWithText("Cartas.1080p", substring = true).fetchSemanticsNodes().isNotEmpty() }
            clickOnUi { onAllNodesWithText("Cartas.1080p", substring = true).onFirst() }
            until("reanuda ep2") { ActivePlayer.session?.engine?.state?.value?.let { it.ready && it.positionMs in 95_000..130_000 } == true }
            snap("p6-reanudado")
        }
    }

    @Test fun error_screen() {
        assumeTrue(out != null && Mpv.available())
        DemoHarness.run(DemoHarness.demoKeys, 1280, 720) { nav, graph ->
            val bad = source("x", "Fuente rota").copy(directUrl = "/no/existe.mkv")
            graph.selectedContent().playQueue(listOf(bad), "Cartas al Mar 1x01", "bad-key")
            runOnUiThread { nav.navigate("player") }
            until("error", 30_000) { onAllNodesWithTag("error_message").fetchSemanticsNodes().isNotEmpty() }
            snap("p5-error")
        }
    }
}
