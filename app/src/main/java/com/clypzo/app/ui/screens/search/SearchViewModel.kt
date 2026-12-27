package com.clypzo.app.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.repository.MediaRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val type: String = "All",
    val genre: String = "",
    val year: String = "",
    val language: String = "",
    val sortBy: String = "Popular",
    val loading: Boolean = false,
    val results: List<ContentSummary> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val page: Int = 1,
    val canLoadMore: Boolean = false,
)

class SearchViewModel(private val repository: MediaRepository) : ViewModel() {
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            repository.recentSearches.collect { recent ->
                _state.update { it.copy(recentSearches = recent) }
            }
        }
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query, page = 1) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(350)
            search(reset = true)
        }
    }

    fun applyFilters(type: String, genre: String, year: String, language: String, sortBy: String) {
        _state.update {
            it.copy(type = type, genre = genre, year = year, language = language, sortBy = sortBy, page = 1)
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch { search(reset = true) }
    }

    fun loadMore() {
        if (_state.value.loading || !_state.value.canLoadMore) return
        _state.update { it.copy(page = it.page + 1) }
        viewModelScope.launch { search(reset = false) }
    }

    fun clearRecentSearches() {
        viewModelScope.launch { repository.clearRecentSearches() }
    }

    private suspend fun search(reset: Boolean) {
        val current = _state.value
        if (current.query.trim().length < 2 && current.genre.isBlank()) {
            _state.update { it.copy(results = emptyList(), loading = false, canLoadMore = false) }
            return
        }
        _state.update { it.copy(loading = true) }
        val type = when (current.type) {
            "Movie" -> "movies"
            "Series" -> "series"
            "Anime" -> "anime"
            else -> null
        }
        val loaded = repository.contents(
            type = type,
            page = current.page,
            limit = 24,
            query = current.query.trim().takeIf { it.isNotBlank() },
            tag = current.genre.takeIf { it.isNotBlank() },
            language = current.language.takeIf { it.isNotBlank() },
        ).filter { current.year.isBlank() || it.year == current.year }
        val sorted = when (current.sortBy) {
            "Top Rated" -> loaded.sortedByDescending { it.rating }
            "Latest" -> loaded.sortedByDescending { it.releaseDate }
            else -> loaded.sortedByDescending { it.views }
        }
        if (current.query.isNotBlank()) repository.addRecentSearch(current.query)
        _state.update {
            it.copy(
                loading = false,
                results = if (reset) sorted else (it.results + sorted).distinctBy { item -> item.type + "/" + item.id },
                canLoadMore = loaded.size >= 24,
            )
        }
    }
}
