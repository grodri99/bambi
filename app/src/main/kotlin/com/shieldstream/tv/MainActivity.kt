package com.shieldstream.tv

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.shieldstream.tv.ambient.AmbientGate
import com.shieldstream.tv.intro.IntroKeyGate
import com.shieldstream.tv.intro.ResumeIntro
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import com.shieldstream.tv.ui.theme.LocalSoftBackdrops
import com.shieldstream.tv.ui.theme.LocalHighResBackdrops
import com.shieldstream.tv.ui.theme.ShieldStreamTheme
import com.shieldstream.tv.watchnext.WatchNextManager
import com.shieldstream.tv.watchnext.WatchNextRequest
import com.shieldstream.tv.watchnext.parseWatchNextRequest
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val watchNextRequest = MutableStateFlow<WatchNextRequest?>(null)

    /** Intro al volver a la app desde segundo plano (no en el arranque, que ya empieza con ella). */
    private val resumeIntro = MutableStateFlow<ResumeIntro?>(null)
    private var stoppedAt = 0L

    @Inject
    lateinit var holder: SelectedContentHolder

    @Inject
    lateinit var trakt: TraktRepository

    @Inject
    lateinit var updates: UpdateRepository

    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var watchNext: WatchNextManager

    @Inject
    lateinit var profiles: ProfileRepository

    @Inject
    lateinit var remote: com.shieldstream.tv.domain.RemoteBridge

    @Inject
    lateinit var nearby: com.shieldstream.tv.domain.NearbyTvs

    override fun onCreate(savedInstanceState: Bundle?) {
        StartupTrace.mark("Activity.onCreate")
        // Si Android cerró Bambi en segundo plano, lo que estaba abierto (la ficha, el vídeo) ya no está en memoria:
        // restaurar la pantalla solo enseñaba «No hay ningún título elegido». Se empieza de nuevo.
        val processRestarted = savedInstanceState != null && !processAlive
        processAlive = true
        super.onCreate(if (processRestarted) null else savedInstanceState)
        StartupTrace.mark("Activity inyectada")
        if (savedInstanceState == null) {
            watchNextRequest.value = parseWatchNextRequest(intent)
        }
        AppColors.applyTheme(profiles.active.value.theme)
        AppColors.applySkin(settings.currentSkin)
        StartupTrace.mark("Activity tema")
        setContent {
            StartupTrace.mark("primera composición")
            val activeProfile by profiles.active.collectAsState()
            LaunchedEffect(activeProfile.theme) { AppColors.applyTheme(activeProfile.theme) }
            val skin by settings.skin.collectAsState(initial = settings.currentSkin)
            LaunchedEffect(skin) { AppColors.applySkin(skin) }
            val lightweightUi by settings.lightweightUi.collectAsState(initial = settings.lightweightUiEnabled)
            val softBackdrops by settings.softBackdrops.collectAsState(initial = settings.softBackdropsEnabled)
            val highResBackdrops by settings.highResBackdrops.collectAsState(initial = settings.highResBackdropsEnabled)
            val extras by settings.extras.collectAsState(initial = settings.currentExtras)
            CompositionLocalProvider(
                LocalLightweightUi provides lightweightUi,
                LocalSoftBackdrops provides softBackdrops,
                LocalHighResBackdrops provides highResBackdrops,
            ) {
                ShieldStreamTheme {
                    AppNavHost(
                        holder = holder,
                        onExit = { finish() },
                        watchNextRequest = watchNextRequest,
                        resumeIntro = resumeIntro,
                        screensaverMinutes = extras.screensaverMinutes,
                        remote = remote,
                        onResumeIntroDone = { done -> if (resumeIntro.value == done) resumeIntro.value = null },
                        onWatchNextHandled = { handled ->
                            if (watchNextRequest.value?.requestedAtNs == handled.requestedAtNs) {
                                watchNextRequest.value = null
                            }
                        },
                    )
                }
            }
        }
    }

    // Durante la intro las teclas del mando son para ella (OK/Atrás la saltan) y no para la pantalla de debajo.
    // Falso positivo conocido de lint: ComponentActivity marca dispatchKeyEvent como restringido, pero sobrescribirlo es legítimo.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Con el salvapantallas a la vista, la primera tecla solo lo quita.
        AmbientGate.onKey?.let { dismiss ->
            if (event.action == KeyEvent.ACTION_UP) dismiss()
            return true
        }
        AmbientGate.lastInput = SystemClock.elapsedRealtime()
        val gate = IntroKeyGate.onKey ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) gate()
        return true
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        AmbientGate.lastInput = SystemClock.elapsedRealtime()
        AmbientGate.onKey?.let { dismiss ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP) dismiss()
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onStop() {
        super.onStop()
        nearby.setVisible(false)
        stoppedAt = SystemClock.elapsedRealtime()
    }

    private companion object {
        /** Lo que dura fresco el Inicio guardado: pasado esto, al volver se recarga. */
        const val RELOAD_AFTER_MS = 30 * 60_000L
        const val ALWAYS_MIN_AWAY_MS = 3_000L

        /** false hasta la primera pantalla de este proceso: distingue un giro o cambio de idioma de un proceso nuevo. */
        var processAlive = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        watchNextRequest.value = parseWatchNextRequest(intent)
    }

    override fun onStart() {
        super.onStart()
        if (stoppedAt > 0L) {
            val away = SystemClock.elapsedRealtime() - stoppedAt
            // Tras mucho rato fuera el Inicio está caducado: la intro sale siempre y lo recarga con sus carátulas.
            // Con "Intro siempre" sale además cada vez que se vuelve (salvo vueltas de un instante).
            val reload = away >= RELOAD_AFTER_MS
            if (reload || (settings.introAlwaysEnabled && away >= ALWAYS_MIN_AWAY_MS)) {
                resumeIntro.value = ResumeIntro(reload = reload, at = SystemClock.elapsedRealtime())
            }
        }
        nearby.setVisible(true)
        watchNext.onForeground()
        trakt.syncActive()
        updates.check(manual = false)
    }
}
