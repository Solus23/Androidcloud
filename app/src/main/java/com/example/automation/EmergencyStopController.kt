package com.example.automation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Offline-capable emergency stop bus shared across UI, foreground notification,
 * test runner, AccessibilityService, and MediaProjection ScreenCaptureService.
 */
object EmergencyStopController {
    private val _stopEpoch = MutableStateFlow(0L)
    val stopEpoch: StateFlow<Long> = _stopEpoch.asStateFlow()

    private val _lastStopReason = MutableStateFlow<String?>(null)
    val lastStopReason: StateFlow<String?> = _lastStopReason.asStateFlow()

    private val listeners = mutableListOf<() -> Unit>()

    @Synchronized
    fun registerListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun unregisterListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun triggerEmergencyStop(reason: String = "Emergency Stop triggered by user") {
        _lastStopReason.value = reason
        _stopEpoch.value = System.currentTimeMillis()
        NexusAccessibilityService.clearApprovedTarget()
        val snapshot = synchronized(this) { listeners.toList() }
        snapshot.forEach { runCatching { it.invoke() } }
    }

    fun clearReason() {
        _lastStopReason.value = null
    }
}
