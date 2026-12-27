package com.clypzo.app.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clypzo.app.data.ContentDetail
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.repository.MediaRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val detail: ContentDetail? = null,
    val selectedSeason: Int = 1,
    val watchlisted: Boolean = false,
    val resumeLabel: String? = null,
)

class DetailViewModel(private val repository: MediaRepository) : ViewModel() {
    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    fun load(summary: ContentSummary) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val detail = repository.detail(summary.type, summary.id)
            val history = repository.latestHistory(summary.type, summary.id)
            _state.value = DetailUiState(
                loading = false,
                detail = detail,
                selectedSeason = detail?.seasons?.firstOrNull() ?: 1,
                watchlisted = repository.isWatchlisted(summary),
                resumeLabel = history?.let {
                    val episode = if (it.season > 0 && it.episode > 0) {
                        "S${it.season}:E${it.episode} • "
                    } else ""
                    "Resume $episode${it.positionMs / 60_000}:${(it.positionMs / 1_000 % 60).toString().padStart(2, '0')}"
                },
            )
        }
    }

    fun selectSeason(season: Int) = _state.update { it.copy(selectedSeason = season) }

    fun toggleWatchlist(summary: ContentSummary) {
        viewModelScope.launch {
            val now = repository.toggleWatchlist(summary)
            _state.update { it.copy(watchlisted = now) }
        }
    }
}
