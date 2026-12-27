package com.shieldstream.tv.home

import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.strings.R as StringsR
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.strings.categoryTitle
import com.shieldstream.tv.strings.localizedTitle
import com.shieldstream.tv.ui.component.onBackKey
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Composable
fun CategoryScreen(
    category: Category,
    filter: HomeFilter,
    onItemClick: (CatalogItem) -> Unit,
    onBack: () -> Unit,
    viewModel: CategoryViewModel = hiltViewModel(key = "category_${category.name}_${filter.name}"),
) {
    LaunchedEffect(category, filter) { viewModel.load(category, filter) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(AppColors.Canvas).onBackKey(enabled = true) { onBack() }) {
        when (val s = state) {
            HomeUiState.Loading -> HomeSkeleton()
            is HomeUiState.Error -> HomeError(s.message, onRetry = { viewModel.load(category, filter, force = true) })
            is HomeUiState.Content -> RowsBrowser(
                rows = s.rows,
                onItemClick = onItemClick,
                onRemoveContinue = {},
                onRemoveMyList = {},
                onExitTop = null,
                onBack = onBack,
                header = category.localizedTitle(),
                onNearEnd = viewModel::loadMore,
                loadFacts = viewModel::titleFacts,
            )
        }
    }
}

@HiltViewModel
class CategoryViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val texts: Texts,
    settings: SettingsRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)

    /** Catálogo infinito (Ajustes): títulos de las tandas siguientes de cada fila, por id de fila. */
    private val infiniteCatalog: StateFlow<Boolean> = settings.infiniteCatalog
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val extraRowItems = MutableStateFlow<Map<String, List<CatalogItem>>>(emptyMap())
    private val nextRowPage = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val loadingMoreRows = java.util.Collections.synchronizedSet(HashSet<String>())

    val uiState: StateFlow<HomeUiState> = combine(
        _uiState,
        settings.homeRowItemLimit,
        infiniteCatalog,
        extraRowItems,
    ) { state, maxItems, infinite, extra ->
        if (state !is HomeUiState.Content) return@combine state
        state.copy(
            rows = state.rows.map { row ->
                if (infinite) {
                    val known = row.items.mapTo(HashSet()) { it.key }
                    row.copy(items = row.items + extra[row.id].orEmpty().filter { it.key !in known }, endless = true)
                } else {
                    row.withItemLimit(maxItems)
                }
            },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState.Loading)
    private var loaded: Pair<Category, HomeFilter>? = null

    suspend fun titleFacts(item: CatalogItem) = catalogRepository.titleFacts(item)

    /** Catálogo infinito: al acercarse al final de [rowId] se pide su tanda siguiente. */
    fun loadMore(rowId: String) {
        if (!infiniteCatalog.value) return
        val filter = loaded?.second ?: return
        val page = nextRowPage[rowId] ?: 2
        if (!loadingMoreRows.add(rowId)) return
        viewModelScope.launch {
            try {
                val known = (uiState.value as? HomeUiState.Content)?.rows?.firstOrNull { it.id == rowId }?.items
                    ?.mapTo(HashSet()) { it.key }.orEmpty()
                loadMoreRowPages(rowId, page, known, nextRowPage, extraRowItems) { p -> catalogRepository.loadMoreRow(filter, rowId, p, 0) }
            } finally {
                loadingMoreRows.remove(rowId)
            }
        }
    }

    fun load(category: Category, filter: HomeFilter, force: Boolean = false) {
        if (!force && loaded == (category to filter) && _uiState.value is HomeUiState.Content) return
        loaded = category to filter
        extraRowItems.value = emptyMap()
        nextRowPage.clear()
        viewModelScope.launch {
            _uiState.value = HomeUiState.Loading
            runCatching { catalogRepository.getCategoryRows(category, filter) }
                .onSuccess { rows ->
                    _uiState.value = if (rows.isEmpty()) {
                        HomeUiState.Error(texts.get(StringsR.string.home_category_empty, texts.categoryTitle(category)))
                    } else {
                        HomeUiState.Content(rows)
                    }
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    _uiState.value = HomeUiState.Error(
                        if (it is java.io.IOException) texts.get(StringsR.string.home_couldn_t_load_the_catalog_check_your)
                        else texts.get(StringsR.string.home_category_load_error, texts.categoryTitle(category)),
                    )
                }
        }
    }
}
