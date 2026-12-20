package com.sokusub.app.service

import android.content.Context
import android.os.PowerManager
import com.sokusub.app.domain.ThermalLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/**
 * Monitors Android PowerManager thermal status and sustained high ASR RTF.
 * Helps prevent thermal throttling during long live-stream translation sessions.
 */
class ThermalMonitor(
    context: Context,
    private val onRecommendFallback: (reason: String) -> Unit
) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val executor = Executors.newSingleThreadExecutor()

    private val _thermalLevel = MutableStateFlow(mapStatus(powerManager.currentThermalStatus))
    val thermalLevel: StateFlow<ThermalLevel> = _thermalLevel.asStateFlow()

    private val _warning = MutableStateFlow<String?>(null)
    val warning: StateFlow<String?> = _warning.asStateFlow()

    private var consecutiveHighRtf = 0
    private var registered = false

    private val listener = PowerManager.OnThermalStatusChangedListener { status ->
        val level = mapStatus(status)
        _thermalLevel.value = level
        if (level.ordinal >= ThermalLevel.MODERATE.ordinal) {
            val msg = "溫控${level.label}，建議切低發熱模式"
            _warning.value = msg
            onRecommendFallback(msg)
        } else if (consecutiveHighRtf < HIGH_RTF_THRESHOLD_COUNT) {
            _warning.value = null
        }
    }

    fun start() {
        if (registered) return
        runCatching {
            powerManager.addThermalStatusListener(executor, listener)
            registered = true
        }
    }

    fun reportRtf(rtf: Float) {
        if (rtf > HIGH_RTF_LIMIT) {
            consecutiveHighRtf++
            if (consecutiveHighRtf >= HIGH_RTF_THRESHOLD_COUNT) {
                val msg = "RTF 持續 > 0.75，建議切 VAD 模式"
                _warning.value = msg
                onRecommendFallback(msg)
            }
        } else {
            consecutiveHighRtf = 0
            if (_thermalLevel.value.ordinal < ThermalLevel.MODERATE.ordinal) {
                _warning.value = null
            }
        }
    }

    fun stop() {
        if (registered) {
            runCatching { powerManager.removeThermalStatusListener(listener) }
            registered = false
        }
        consecutiveHighRtf = 0
        _warning.value = null
    }

    fun shutdown() {
        stop()
        executor.shutdownNow()
    }

    private fun mapStatus(status: Int): ThermalLevel {
        return when (status) {
            PowerManager.THERMAL_STATUS_NONE -> ThermalLevel.NONE
            PowerManager.THERMAL_STATUS_LIGHT -> ThermalLevel.LIGHT
            PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> ThermalLevel.SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalLevel.CRITICAL
            else -> ThermalLevel.NONE
        }
    }

    companion object {
        private const val HIGH_RTF_LIMIT = 0.75f
        private const val HIGH_RTF_THRESHOLD_COUNT = 8
    }
}
