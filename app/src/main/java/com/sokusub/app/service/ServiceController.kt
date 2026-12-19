package com.sokusub.app.service

import com.sokusub.app.data.AsrMode
import com.sokusub.app.data.AudioSourceMode
import com.sokusub.app.domain.HudMetrics
import com.sokusub.app.domain.SubtitleLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ServiceRuntimeState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isFeederRunning: Boolean = false,
    val audioSource: AudioSourceMode = AudioSourceMode.SYSTEM_PLAYBACK,
    val activeAsrMode: AsrMode = AsrMode.STREAMING_ZIPFORMER,
    val isClickThrough: Boolean = false,
    val hud: HudMetrics = HudMetrics(),
    val latestLines: List<SubtitleLine> = emptyList(),
    val latestPartial: String = "",
    val lastError: String? = null,
    val statusMessage: String = "待命中"
)

object ServiceController {
    private val _state = MutableStateFlow(ServiceRuntimeState())
    val state: StateFlow<ServiceRuntimeState> = _state.asStateFlow()

    fun update(transform: (ServiceRuntimeState) -> ServiceRuntimeState) {
        _state.update(transform)
    }

    fun clearError() {
        _state.update { it.copy(lastError = null) }
    }

    fun reset() {
        _state.value = ServiceRuntimeState()
    }
}
