package com.shieldstream.tv.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.shieldstream.tv.model.Lang
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** Hora a la que acabaría algo al que le quedan [remainingMs] si se ve de seguido ("23:40"); null si no se sabe. */
@Composable
fun rememberEndsAt(remainingMs: Long?): String? {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            now = System.currentTimeMillis()
        }
    }
    val minute = (now + (remainingMs?.takeIf { it > 0 } ?: return null)) / 60_000L
    return remember(minute, Lang.current) {
        DateFormat.getTimeInstance(DateFormat.SHORT, Lang.locale).format(Date(minute * 60_000L))
    }
}
