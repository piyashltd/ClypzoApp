package com.clypzo.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.repository.MediaRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val filter: String = "All",
    val trending: List<ContentSummary> = emptyList(),
    val latest: List<ContentSummary> = emptyList(),
    val topRated: List<ContentSummary> = emptyList(),
)

class HomeViewModel(private val repository: MediaRepository) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init { refresh() }

    fun selectFilter(filter: String) {
        _state.update { it.copy(filter = filter) }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching {
                val type = when (_state.value.filter) {
                    "Movies" -> "movies"
                    "Series" -> "series"
                    "Asian Drama" -> "drama"
                    "Anime" -> "anime"
                    else -> null
                }
                val trending = repository.trending(14).first
                val latest = repository.contents(type = type, limit = 24)
                HomeUiState(
                    loading = false,
                    filter = _state.value.filter,
                    trending = trending,
                    latest = latest,
                    topRated = latest.sortedByDescending { it.rating },
                )
            }.onSuccess { loaded -> _state.value = loaded }
                .onFailure { error ->
                    _state.update {
                        it.copy(loading = false, error = error.message ?: "Could not load")
                    }
                }
        }
    }
}
