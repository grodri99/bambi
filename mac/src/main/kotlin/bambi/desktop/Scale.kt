package bambi.desktop

import kotlin.math.min

/** Las pantallas están pensadas para 960×540 dp (la tele): la densidad hace que ese lienzo llene la ventana. */
fun tvDensity(widthPx: Int, heightPx: Int): Float = min(widthPx / 960f, heightPx / 540f)
