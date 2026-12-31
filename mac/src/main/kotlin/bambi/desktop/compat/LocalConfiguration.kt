package androidx.compose.ui.platform

import androidx.compose.runtime.Composable

/** Configuración de Android: aquí, el alto de la ventana con la escala de la tele. */
class Configuration(val screenHeightDp: Int)

object LocalConfiguration {
    val current: Configuration
        @Composable get() = Configuration((LocalWindowInfo.current.containerSize.height / LocalDensity.current.density).toInt())
}
