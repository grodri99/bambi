package androidx.compose.ui.window

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color

/** Diálogo a pantalla completa sin el velo oscuro de Compose: el panel que va dentro ya pinta el suyo. */
@OptIn(ExperimentalComposeUiApi::class)
fun undimmedDialogProperties() = DialogProperties(usePlatformDefaultWidth = false, scrimColor = Color.Transparent)

class DialogWindow {
    @Suppress("UNUSED_PARAMETER")
    fun setDimAmount(amount: Float) = Unit
}

/** Nadie lo implementa en el Mac; ver `LocalView`. */
interface DialogWindowProvider {
    val window: DialogWindow
}
