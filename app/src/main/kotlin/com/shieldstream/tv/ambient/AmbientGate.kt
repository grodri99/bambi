package com.shieldstream.tv.ambient

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.shieldstream.tv.home.AmbientScreen
import com.shieldstream.tv.home.AmbientViewModel
import kotlinx.coroutines.delay

/** Cuándo se tocó el mando por última vez y, con el salvapantallas a la vista, a quién le toca la tecla que lo quita. */
object AmbientGate {
    @Volatile
    var lastInput: Long = SystemClock.elapsedRealtime()

    @Volatile
    var onKey: (() -> Unit)? = null
}

/** Salvapantallas dentro de la app tras [minutes] sin tocar nada, solo donde [allowed] (nunca sobre un vídeo). */
@Composable
fun AmbientOverlay(minutes: Int, allowed: Boolean) {
    var visible by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(minutes, allowed) {
        visible = false
        if (minutes <= 0 || !allowed) return@LaunchedEffect
        // Llegar a una pantalla (o volver a la app) cuenta como actividad.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            AmbientGate.lastInput = SystemClock.elapsedRealtime()
            while (true) {
                delay(5_000)
                if (SystemClock.elapsedRealtime() - AmbientGate.lastInput >= minutes * 60_000L) visible = true
            }
        }
    }
    if (!visible) return
    DisposableEffect(Unit) {
        AmbientGate.onKey = {
            AmbientGate.lastInput = SystemClock.elapsedRealtime()
            visible = false
        }
        onDispose { AmbientGate.onKey = null }
    }
    AmbientScreen(hiltViewModel<AmbientViewModel>().slides)
}
