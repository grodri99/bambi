package com.shieldstream.tv.ui.component

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

const val LOOP_MIN_ITEMS = 8

fun shouldLoop(size: Int): Boolean = size >= LOOP_MIN_ITEMS

fun loopStartIndex(size: Int): Int {
    if (size <= 0) return 0
    val middle = Int.MAX_VALUE / 2
    return middle - middle % size
}

fun firstVirtualIndex(size: Int): Int = if (shouldLoop(size)) loopStartIndex(size) else 0

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun rememberLoopingRowState(size: Int, loop: Boolean = shouldLoop(size)): LazyListState {
    // Recordada a propósito: rememberLazyListState la usa como clave, así que con una nueva en cada recomposición la
    // fila perdía la posición y volvía al principio (al cargar más títulos con el catálogo infinito, #41).
    val prefetch = remember { androidx.compose.foundation.lazy.LazyListPrefetchStrategy(nestedPrefetchItemCount = 7) }
    return rememberLazyListState(
        initialFirstVisibleItemIndex = if (loop) loopStartIndex(size) else 0,
        prefetchStrategy = prefetch,
    )
}

fun <T> LazyListScope.loopingItems(
    items: List<T>,
    loop: Boolean = shouldLoop(items.size),
    content: @Composable LazyItemScope.(virtualIndex: Int, index: Int, item: T) -> Unit,
) {
    val size = items.size
    if (size == 0) return
    val count = if (loop) Int.MAX_VALUE else size
    items(count = count, key = { it }) { virtual ->
        val index = virtual % size
        content(virtual, index, items[index])
    }
}
