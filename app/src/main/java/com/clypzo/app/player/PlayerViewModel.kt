package com.clypzo.app.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.repository.MediaRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerUiState(
    val title: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val subtitleDelayMs: Long = 0L,
    val autoPlayCountdownSeconds: Int? = null,
)

class PlayerViewModel(private val repository: MediaRepository) : ViewModel() {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    fun setSpeed(speed: Float) = _state.update { it.copy(speed = speed) }
    fun setSubtitleDelay(delayMs: Long) = _state.update { it.copy(subtitleDelayMs = delayMs) }

    fun saveProgress(
        summary: ContentSummary,
        season: Int?,
        episode: Int?,
        positionMs: Long,
        durationMs: Long,
        streamUrl: String,
    ) {
        _state.update { it.copy(positionMs = positionMs, durationMs = durationMs) }
        viewModelScope.launch {
            repository.recordProgress(summary, season, episode, positionMs = positionMs, durationMs = durationMs)
        }
    }
}
