package com.shieldstream.tv

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.shieldstream.tv.intro.IntroKeyGate
import com.shieldstream.tv.intro.ResumeIntro
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import com.shieldstream.tv.ui.theme.LocalTouchUi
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

    override fun onCreate(savedInstanceState: Bundle?) {
        StartupTrace.mark("Activity.onCreate")
        super.onCreate(savedInstanceState)
        StartupTrace.mark("Activity inyectada")
        enterImmersiveMode()
        if (savedInstanceState == null) {
            watchNextRequest.value = parseWatchNextRequest(intent)
        }
        AppColors.applyTheme(profiles.active.value.theme)
        StartupTrace.mark("Activity tema")
        setContent {
            StartupTrace.mark("primera composición")
            val activeProfile by profiles.active.collectAsState()
            LaunchedEffect(activeProfile.theme) { AppColors.applyTheme(activeProfile.theme) }
            val lightweightUi by settings.lightweightUi.collectAsState(initial = settings.lightweightUiEnabled)
            val softBackdrops by settings.softBackdrops.collectAsState(initial = settings.softBackdropsEnabled)
            val highResBackdrops by settings.highResBackdrops.collectAsState(initial = settings.highResBackdropsEnabled)
            CompositionLocalProvider(
                LocalLightweightUi provides lightweightUi,
                LocalSoftBackdrops provides softBackdrops,
                LocalHighResBackdrops provides highResBackdrops,
                LocalTouchUi provides BuildConfig.MOBILE_UI,
            ) {
                ShieldStreamTheme {
                    val content: @Composable () -> Unit = {
                        AppNavHost(
                            holder = holder,
                            onExit = { finish() },
                            watchNextRequest = watchNextRequest,
                            resumeIntro = resumeIntro,
                            onResumeIntroDone = { done -> if (resumeIntro.value == done) resumeIntro.value = null },
                            onWatchNextHandled = { handled ->
                                if (watchNextRequest.value?.requestedAtNs == handled.requestedAtNs) {
                                    watchNextRequest.value = null
                                }
                            },
                        )
                    }
                    if (BuildConfig.MOBILE_UI) MobileDensityScale(content) else content()
                }
            }
        }
    }

    // Durante la intro las teclas del mando son para ella (OK/Atrás la saltan) y no para la pantalla de debajo.
    // Falso positivo conocido de lint: ComponentActivity marca dispatchKeyEvent como restringido, pero sobrescribirlo es legítimo.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val gate = IntroKeyGate.onKey ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) gate()
        return true
    }

    // En móvil/tablet no hay mando: tocar salta la intro, igual que OK/Atrás en la tele.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val gate = IntroKeyGate.onKey ?: return super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP) gate()
        return true
    }

    // La app móvil va a pantalla completa (sin barra de estado ni de navegación); se muestran al deslizar desde el borde.
    private fun enterImmersiveMode() {
        if (!BuildConfig.MOBILE_UI) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode()
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = SystemClock.elapsedRealtime()
    }

    private companion object {
        /** Lo que dura fresco el Inicio guardado: pasado esto, al volver se recarga. */
        const val RELOAD_AFTER_MS = 30 * 60_000L
        const val ALWAYS_MIN_AWAY_MS = 3_000L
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
        watchNext.onForeground()
        trakt.syncActive()
        updates.check(manual = false)
    }
}
