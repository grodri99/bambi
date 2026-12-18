package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import bambi.desktop.input.BackDispatcher

/** Igual que en Android: el último registrado y activo recibe el «atrás». */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val current by rememberUpdatedState(onBack)
    val on by rememberUpdatedState(enabled)
    DisposableEffect(Unit) {
        val entry = BackDispatcher.Entry({ on }, { current() })
        BackDispatcher.register(entry)
        onDispose { BackDispatcher.unregister(entry) }
    }
}

class PermissionLauncher(private val onResult: (Boolean) -> Unit) {
    /** En Mac no hay permisos de ejecución: se concede al momento. */
    @Suppress("UNUSED_PARAMETER")
    fun launch(permission: String) = onResult(true)
}

@Composable
fun <I, O> rememberLauncherForActivityResult(
    @Suppress("UNUSED_PARAMETER") contract: androidx.activity.result.contract.ActivityResultContract<I, O>,
    onResult: (O) -> Unit,
): PermissionLauncher {
    @Suppress("UNCHECKED_CAST")
    return androidx.compose.runtime.remember { PermissionLauncher { onResult(it as O) } }
}
