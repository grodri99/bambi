package com.shieldstream.tv.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.shieldstream.tv.model.AppSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Cambiar ajustes con la app abierta: en la 1.0.13 se cerraba al elegir otro tema y cerrar el panel. */
@OptIn(ExperimentalComposeUiApi::class)
class ThemeSwitchTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Before
    fun art() {
        Art.dir = tmp.newFolder("art")
    }

    private fun app(screen: Screen, first: AppSkin, height: Int = 880, block: (ConfigStore, ImageComposeScene, () -> Unit) -> Unit) {
        val config = ConfigStore(File(tmp.newFolder(), "config.json")).apply { save(DesktopConfig(tmdbKey = "demo", debridKey = "demo", skin = first.name)) }
        val profiles = ProfileStore(tmp.newFolder())
        val navigator = Navigator(Screen.Home).apply { if (screen != Screen.Home) open(screen) }
        val scene = ImageComposeScene(width = 1600, height = height, density = Density(1f)) {
            BambiApp(FakeRepository(), config, profiles, navigator, Session(profiles.profiles.first()), downloads = null)
        }
        var time = 0L
        try {
            block(config, scene) { repeat(5) { scene.render(time).close(); time += 100_000_000L; Thread.sleep(3) } }
        } finally {
            scene.close()
        }
    }

    private val pairs = AppSkin.entries.flatMap { a -> AppSkin.entries.filter { it != a }.map { a to it } }

    @Test
    fun `the theme can be changed from its panel`() {
        SettingsTourHook.tab = SettingsTab.LOOK
        val failures = ArrayList<String>()
        try {
            for ((from, to) in pairs.filter { AppSkin.BAMBI in it.toList() }) app(Screen.Settings, from) { config, scene, run ->
                fun click(x: Float, y: Float) {
                    val at = Offset(x, y)
                    scene.sendPointerEvent(PointerEventType.Move, at)
                    run()
                    scene.sendPointerEvent(PointerEventType.Press, at)
                    scene.sendPointerEvent(PointerEventType.Release, at)
                    run()
                }
                runCatching {
                    run(); run()
                    click(900f, 170f)
                    // Las opciones del panel, de arriba abajo.
                    click(1_360f, 230f + 108f * to.ordinal)
                    check(config.current.appSkin == to) { "sigue ${config.current.appSkin}" }
                    // Otra vez, volver al de antes y cerrar el panel: por Escape y pulsando fuera.
                    click(1_360f, 230f + 108f * from.ordinal)
                    check(config.current.appSkin == from) { "no vuelve: ${config.current.appSkin}" }
                    click(1_360f, 230f + 108f * to.ordinal)
                    checkNotNull(BackPress.handler) { "sin panel" }.invoke()
                    run()
                    scene.sendPointerEvent(PointerEventType.Move, Offset(900f, 330f))
                    run()
                    click(900f, 170f)
                    click(400f, 600f)
                    run()
                }.onFailure { failures += "$from → $to: ${it.stackTraceToString().lines().take(24).joinToString("\n")}" }
            }
        } finally {
            SettingsTourHook.tab = null
        }
        assertEquals("", failures.joinToString("\n\n"))
    }

    /** Pulsa cada fila de cada sección y, si abre un panel, varias de sus opciones; luego lo cierra. */
    @Test
    fun `every setting can be touched`() {
        val failures = ArrayList<String>()
        var panels = 0
        try {
            // Sin Sistema ni Descargas, que abren ventanas de Windows para elegir archivos.
            for (tab in SettingsTab.entries - SettingsTab.ABOUT - SettingsTab.DOWNLOADS) {
                SettingsTourHook.tab = tab
                app(Screen.Settings, AppSkin.BAMBI, height = 1_900) { _, scene, run ->
                    fun click(x: Float, y: Float) {
                        val at = Offset(x, y)
                        scene.sendPointerEvent(PointerEventType.Move, at)
                        run()
                        scene.sendPointerEvent(PointerEventType.Press, at)
                        scene.sendPointerEvent(PointerEventType.Release, at)
                        run()
                    }
                    run()
                    for (y in 160..1_560 step 70) {
                        val error = runCatching {
                            click(900f, y.toFloat())
                            if (BackPress.handler != null) {
                                panels++
                                for (option in listOf(230f, 330f)) if (BackPress.handler != null) click(1_330f, option)
                                BackPress.handler?.invoke()
                                run()
                                scene.sendPointerEvent(PointerEventType.Move, Offset(700f, y + 20f))
                                run()
                            }
                        }.exceptionOrNull() ?: continue
                        // Abrir el navegador no se puede sin pantalla; lo demás, sí es un fallo.
                        if (error is java.awt.HeadlessException) continue
                        failures += "${tab.name} a $y: ${error.stackTraceToString().lines().take(24).joinToString("\n")}"
                        break
                    }
                }
            }
        } finally {
            SettingsTourHook.tab = null
        }
        assertEquals("", failures.joinToString("\n\n"))
        assertTrue("paneles abiertos: $panels", panels > 12)
    }

    @Test
    fun `every screen survives a theme change`() {
        val failures = ArrayList<String>()
        val screens = listOf(Screen.Home, Screen.Shows, Screen.MyList, Screen.Search, Screen.Releases, Screen.Settings, Screen.WhatToWatch, Screen.Details(FakeRepository.movie(1)), Screen.Details(FakeRepository.show(2)))
        for (screen in screens) app(screen, AppSkin.BAMBI) { config, _, run ->
            run()
            for (skin in listOf(AppSkin.CLASSIC, AppSkin.OLED, AppSkin.GLASS, AppSkin.CLASSIC, AppSkin.BAMBI, AppSkin.GLASS, AppSkin.BAMBI)) {
                val from = config.current.appSkin
                val error = runCatching { config.save(config.current.copy(skin = skin.name)); run() }.exceptionOrNull() ?: continue
                failures += "${screen::class.simpleName} $from → $skin: ${error.stackTraceToString().lines().take(24).joinToString("\n")}"
                break
            }
        }
        assertEquals("", failures.joinToString("\n\n"))
    }
}
