package com.betsuni.proj20mb.media

import com.betsuni.proj20mb.model.CompressionConfig
import com.betsuni.proj20mb.model.CompressionJobState
import com.betsuni.proj20mb.model.EncodingPlan
import com.betsuni.proj20mb.model.VideoMetadata
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CompressionRequest(
    val metadata: VideoMetadata,
    val config: CompressionConfig,
    val plan: EncodingPlan
)

object CompressionCoordinator {
    private val _state = MutableStateFlow<CompressionJobState>(CompressionJobState.Idle)
    val state: StateFlow<CompressionJobState> = _state.asStateFlow()

    @Volatile
    var pendingRequest: CompressionRequest? = null

    fun updateState(newState: CompressionJobState) {
        _state.value = newState
    }

    fun reset() {
        pendingRequest = null
        _state.value = CompressionJobState.Idle
    }
}
