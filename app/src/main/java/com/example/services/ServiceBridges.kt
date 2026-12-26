package com.example.services

import com.example.core.model.NotificationSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory reactive store for active notifications read by SananNotificationListenerService.
 * Kept strictly in RAM for user privacy (never persisted to disk or sent to cloud automatically).
 */
object NotificationStore {
    private val _notifications = MutableStateFlow<List<NotificationSummary>>(emptyList())
    val notifications: StateFlow<List<NotificationSummary>> = _notifications.asStateFlow()

    private val _isListenerConnected = MutableStateFlow(false)
    val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

    fun setConnected(connected: Boolean) {
        _isListenerConnected.value = connected
        if (!connected) {
            _notifications.value = emptyList()
        }
    }

    fun upsert(summary: NotificationSummary) {
        _notifications.update { current ->
            (listOf(summary) + current.filterNot { it.key == summary.key }).take(25)
        }
    }

    fun removeByKey(key: String) {
        _notifications.update { current -> current.filterNot { it.key == key } }
    }

    fun replaceAll(items: List<NotificationSummary>) {
        _notifications.value = items.sortedByDescending { it.postedAt }.take(25)
    }

    fun clear() {
        _notifications.value = emptyList()
    }
}

/**
 * Bridge exposing user-authorized AccessibilityService actions without leaking Activity references.
 */
object AccessibilityBridge {
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _lastPackage = MutableStateFlow("")
    val lastPackage: StateFlow<String> = _lastPackage.asStateFlow()

    @Volatile
    private var serviceRef: SananAccessibilityService? = null

    fun attach(service: SananAccessibilityService) {
        serviceRef = service
        _isConnected.value = true
    }

    fun detach() {
        serviceRef = null
        _isConnected.value = false
    }

    fun updateForegroundPackage(pkg: String) {
        if (pkg.isNotBlank()) _lastPackage.value = pkg
    }

    fun performGlobalAction(action: Int): Boolean {
        return serviceRef?.performGlobalAction(action) ?: false
    }

    fun readVisibleScreenSummary(): String? {
        return serviceRef?.readVisibleTextSummary()
    }

    fun clickByText(query: String): Boolean {
        return serviceRef?.clickNodeByText(query) ?: false
    }

    fun scroll(forward: Boolean): Boolean {
        return serviceRef?.scrollScreen(forward) ?: false
    }

    fun lockScreen(): Boolean {
        return serviceRef?.lockScreenNow() ?: false
    }

    fun takeScreenshot(): Boolean {
        return serviceRef?.takeScreenshotNow() ?: false
    }
}

/**
 * Shared state bus between SananForegroundService and the UI layer.
 */
object ServiceStateBus {
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _isMicCapturing = MutableStateFlow(false)
    val isMicCapturing: StateFlow<Boolean> = _isMicCapturing.asStateFlow()

    private val _wakeWordHits = MutableStateFlow(0)
    val wakeWordHits: StateFlow<Int> = _wakeWordHits.asStateFlow()

    fun setRunning(running: Boolean) {
        _isRunning.value = running
        if (!running) {
            _isMicCapturing.value = false
            _isPaused.value = false
        }
    }

    fun setPaused(paused: Boolean) {
        _isPaused.value = paused
        if (paused) _isMicCapturing.value = false
    }

    fun setMicCapturing(capturing: Boolean) {
        _isMicCapturing.value = capturing
    }

    fun recordWakeWordHit() {
        _wakeWordHits.update { it + 1 }
    }
}
