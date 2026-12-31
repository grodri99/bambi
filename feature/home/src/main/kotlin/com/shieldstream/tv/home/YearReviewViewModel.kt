package com.shieldstream.tv.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.ImageShare
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.YearReviewRepository
import com.shieldstream.tv.model.Profile
import com.shieldstream.tv.model.YearReview
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import javax.inject.Inject

internal sealed interface YearUiState {
    data object Loading : YearUiState

    /** Se ha visto muy poco. */
    data object Empty : YearUiState
    data object Failed : YearUiState
    data class Ready(val review: YearReview) : YearUiState
}

@HiltViewModel
class YearReviewViewModel @Inject constructor(
    private val reviews: YearReviewRepository,
    private val images: ImageShare,
    profiles: ProfileRepository,
) : ViewModel() {
    val year: Int = Calendar.getInstance().let { YearReview.yearFor(it) ?: it.get(Calendar.YEAR) }
    val profile: Profile = profiles.active.value

    private val _state = MutableStateFlow<YearUiState>(YearUiState.Loading)
    internal val state: StateFlow<YearUiState> = _state.asStateFlow()

    /** Dirección de la imagen del resumen, para el QR. */
    private val _shareUrl = MutableStateFlow<String?>(null)
    val shareUrl: StateFlow<String?> = _shareUrl.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = YearUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                reviews.load(year)?.let { YearUiState.Ready(it) } ?: YearUiState.Empty
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                YearUiState.Failed
            }
        }
    }

    fun share(png: ByteArray) {
        if (_shareUrl.value != null) return
        viewModelScope.launch {
            _shareUrl.value = withContext(Dispatchers.IO) { runCatching { images.share(png, "bambi-$year.png") }.getOrNull() }
        }
    }

    override fun onCleared() = images.stop()
}
