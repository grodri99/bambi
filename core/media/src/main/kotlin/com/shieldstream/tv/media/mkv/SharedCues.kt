package com.shieldstream.tv.media.mkv

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi

/**
 * El índice de los últimos MKV abiertos. En un remux con muchos subtítulos ocupa varios megas y tarda segundos en llegar:
 * si el reproductor ya lo ha leído, quien saca las miniaturas no tiene que volver a pedirlo.
 */
@OptIn(UnstableApi::class)
internal object SharedCues {
    private const val MAX_ENTRIES = 2

    private val entries = object : LinkedHashMap<Uri, KeyframeCues>(MAX_ENTRIES + 1, 1f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Uri, KeyframeCues>?): Boolean = size > MAX_ENTRIES
    }

    @Synchronized
    fun put(uri: Uri, cues: KeyframeCues) {
        entries[uri] = cues
    }

    @Synchronized
    fun get(uri: Uri): KeyframeCues? = entries[uri]
}
