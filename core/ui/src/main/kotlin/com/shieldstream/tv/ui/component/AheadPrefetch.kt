package com.shieldstream.tv.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListPrefetchScope
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Prepara las filas siguientes mientras no se mueve nada. Lo normal es prepararlas al empezar a desplazarse, y con el
 * mando cada pulsación baja una fila entera: la nueva se construía en plena animación y daba un tirón.
 */
@OptIn(ExperimentalFoundationApi::class)
private class AheadPrefetchStrategy(private val ahead: Int) : LazyListPrefetchStrategy {
    private val handles = HashMap<Int, LazyLayoutPrefetchState.PrefetchHandle>()

    override fun LazyListPrefetchScope.onScroll(delta: Float, layoutInfo: LazyListLayoutInfo) = Unit

    override fun LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyListLayoutInfo) {
        val last = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return
        val wanted = (last + 1)..minOf(last + ahead, layoutInfo.totalItemsCount - 1)
        val stale = handles.keys.filter { it !in wanted }
        stale.forEach { index -> handles.remove(index)?.cancel() }
        wanted.forEach { index -> if (index !in handles) handles[index] = schedulePrefetch(index) }
    }

    override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) = Unit
}

/** Estado de una lista vertical de filas que prepara con antelación las [ahead] siguientes. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberAheadListState(ahead: Int = 2): LazyListState {
    val strategy = remember { AheadPrefetchStrategy(ahead) }
    return rememberLazyListState(prefetchStrategy = strategy)
}
