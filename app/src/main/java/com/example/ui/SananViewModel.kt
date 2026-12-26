package com.example.ui

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.core.model.AssistantPhase
import com.example.core.model.ChatMessage
import com.example.core.model.ContactMatch
import com.example.core.model.GeminiConnectionState
import com.example.core.model.LaunchableApp
import com.example.core.model.MessageSender
import com.example.core.model.NoteItem
import com.example.core.model.NotificationSummary
import com.example.core.model.PendingActionType
import com.example.core.model.PendingConfirmation
import com.example.core.model.PrivacyAuditEntry
import com.example.core.model.ProcessingSource
import com.example.core.model.SystemStatus
import com.example.core.model.UserPreferences
import com.example.services.AccessibilityBridge
import com.example.services.NotificationStore
import com.example.services.SananForegroundService
import com.example.services.ServiceStateBus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SananViewModel(
    application: Application,
    val container: AppContainer
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val controller = container.controller

    val messages: StateFlow<List<ChatMessage>> = container.repository.messages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<NoteItem>> = container.repository.notes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLog: StateFlow<List<PrivacyAuditEntry>> = container.repository.auditLog
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<UserPreferences> = controller.preferences
    val phase: StateFlow<AssistantPhase> = controller.phase
    val pendingConfirmation: StateFlow<PendingConfirmation?> = controller.pendingConfirmation
    val geminiState: StateFlow<GeminiConnectionState> = controller.geminiState
    val continuousConversation: StateFlow<Boolean> = controller.continuousConversation

    val notifications: StateFlow<List<NotificationSummary>> = NotificationStore.notifications
    val lastForegroundPackage: StateFlow<String> = AccessibilityBridge.lastPackage
    val partialTranscript: StateFlow<String> = controller.recognizer.partialText
    val rmsLevel: StateFlow<Float> = controller.recognizer.rmsLevel

    private val _contactResults = MutableStateFlow<List<ContactMatch>>(emptyList())
    val contactResults: StateFlow<List<ContactMatch>> = _contactResults.asStateFlow()

    private val _launchableApps = MutableStateFlow<List<LaunchableApp>>(emptyList())
    val launchableApps: StateFlow<List<LaunchableApp>> = _launchableApps.asStateFlow()

    private val _transientNotice = MutableStateFlow<String?>(null)
    val transientNotice: StateFlow<String?> = _transientNotice.asStateFlow()

    private val _systemStatus = MutableStateFlow(SystemStatus())
    val systemStatus: StateFlow<SystemStatus> = _systemStatus.asStateFlow()

    init {
        refreshSystemStatus()
        loadApps()
        observeSharedState()
        seedWelcomeIfEmpty()
    }

    private fun observeSharedState() {
        viewModelScope.launch {
            controller.notice.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    _transientNotice.value = msg
                    controller.notice.value = null
                }
            }
        }

        viewModelScope.launch {
            controller.lastActionTimestamp.collect { ts ->
                if (ts > 0L) refreshSystemStatus()
            }
        }

        viewModelScope.launch {
            combine(
                container.ttsEngine.isReady,
                container.ttsEngine.activeVoiceLabel,
                container.ttsEngine.availableArabicVoices
            ) { ready, label, voices ->
                Triple(ready, label, voices)
            }.collect { (ready, label, voices) ->
                _systemStatus.update {
                    it.copy(
                        ttsReady = ready,
                        activeVoiceLabel = label,
                        activeArabicVoices = voices
                    )
                }
            }
        }

        viewModelScope.launch {
            combine(
                NotificationStore.isListenerConnected,
                AccessibilityBridge.isConnected,
                ServiceStateBus.isRunning
            ) { notifOk, accessOk, fgsOk ->
                Triple(notifOk, accessOk, fgsOk)
            }.collect { (notifOk, accessOk, fgsOk) ->
                _systemStatus.update {
                    it.copy(
                        notificationListenerEnabled = notifOk,
                        accessibilityEnabled = accessOk,
                        foregroundServiceRunning = fgsOk
                    )
                }
            }
        }
    }

    private fun seedWelcomeIfEmpty() {
        viewModelScope.launch {
            val existing = container.repository.messages.first()
            if (existing.isEmpty()) {
                container.repository.addMessage(
                    sender = MessageSender.SANAN,
                    text = "أهلين وسهلين! أنا سنان الذكية، صرت مربوطة مباشرة بـ Gemini لأفهم كل حكيك الطبيعي باللهجة السورية وأنفّذ أوامر هاتفك — من السطوع، الصامت، الفلاش، الصوت، المنبه والمؤقت، لحد النقر والتمرير ولقطة الشاشة وقفلها. افتحي تبويب الخصوصية لتفعيل الصلاحيات الكاملة!",
                    source = ProcessingSource.CLOUD_GEMINI
                )
            }
        }
    }

    fun loadApps() {
        viewModelScope.launch {
            _launchableApps.value = container.deviceControlManager.getQuickLaunchApps()
        }
    }

    fun refreshSystemStatus() {
        val micOk = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val contactsOk = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        val notifPermOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true

        val dm = container.deviceControlManager
        val battery = dm.getBatteryInfo()
        _systemStatus.update {
            it.copy(
                micPermissionGranted = micOk,
                contactsPermissionGranted = contactsOk,
                notificationsPermissionGranted = notifPermOk,
                notificationListenerEnabled = NotificationStore.isListenerConnected.value,
                accessibilityEnabled = AccessibilityBridge.isConnected.value,
                batteryOptIgnored = dm.isIgnoringBatteryOptimizations(),
                overlayGranted = Settings.canDrawOverlays(appContext),
                writeSettingsGranted = dm.canWriteSettings(),
                dndPolicyGranted = dm.hasDndPolicyAccess(),
                isOnline = dm.isOnline(),
                batteryPercent = battery.percent,
                isCharging = battery.isCharging,
                volumePercent = dm.getVolumePercent(),
                brightnessPercent = dm.getBrightnessPercent(),
                ringerModeLabel = dm.getRingerModeLabel(),
                flashlightOn = dm.isFlashlightOn(),
                hasFlashlight = dm.hasFlashlight,
                foregroundServiceRunning = ServiceStateBus.isRunning.value,
                speechRecognitionAvailable = controller.recognizer.isAvailable
            )
        }
    }

    fun clearNotice() {
        _transientNotice.value = null
    }

    fun restoreBackgroundListening() {
        refreshSystemStatus()
        viewModelScope.launch {
            val prefs = container.preferencesRepository.preferences.first()
            val micOk = ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (prefs.foregroundServiceEnabled &&
                prefs.micEnabled &&
                micOk &&
                !ServiceStateBus.isRunning.value
            ) {
                runCatching { SananForegroundService.start(appContext) }
            }
        }
    }

    fun triggerLockScreenWakeListen() {
        refreshSystemStatus()
        if (preferences.value.micEnabled && _systemStatus.value.micPermissionGranted) {
            controller.listenNow()
        }
    }

    fun toggleListening() {
        refreshSystemStatus()
        if (!preferences.value.micEnabled) {
            _transientNotice.value = "الميكروفون مطفأ من إعدادات الخصوصية. فعّليه أولاً."
            return
        }
        if (!_systemStatus.value.micPermissionGranted) {
            _transientNotice.value = "يلزم منح إذن الميكروفون لبدء الاستماع."
            return
        }
        controller.toggleListening()
    }

    fun simulateWakeWordTest() {
        ServiceStateBus.recordWakeWordHit()
        viewModelScope.launch {
            container.repository.logAudit("كلمة النداء", "تم اختبار النداء المحلي: يا سنان")
        }
        controller.greetAfterWakeWord()
    }

    fun submitUserText(rawText: String) {
        refreshSystemStatus()
        controller.submitUserText(rawText)
    }

    fun toggleContinuousConversation() {
        controller.toggleContinuousConversation()
    }

    fun testGeminiConnection() {
        refreshSystemStatus()
        controller.testGeminiConnection()
    }

    // Contact Confirmation Workflows
    fun confirmPendingAction(editedBody: String) = controller.confirmPendingAction(editedBody)
    fun cancelPendingAction() = controller.cancelPendingAction()

    fun searchContacts(query: String) {
        refreshSystemStatus()
        if (!_systemStatus.value.contactsPermissionGranted) {
            _transientNotice.value = "يلزم منح إذن جهات الاتصال للبحث."
            return
        }
        _contactResults.value = container.contactWorkflowManager.searchContacts(query, limit = 10)
    }

    fun requestContactAction(contact: ContactMatch, type: PendingActionType, defaultBody: String = "") {
        controller.requestConfirmation(
            PendingConfirmation(
                type = type,
                contactName = contact.displayName,
                phoneNumber = contact.phoneNumber,
                messageBody = defaultBody
            )
        )
    }

    // Device Controls & Permission Openers
    fun toggleFlashlight() {
        val res = container.deviceControlManager.toggleFlashlight()
        viewModelScope.launch {
            val msg = res.getOrElse { it.message ?: "الفلاش غير متاح." }
            _transientNotice.value = msg
            container.repository.logAudit("تحكم بالفلاش", msg)
            refreshSystemStatus()
        }
    }

    fun adjustVolume(direction: Int) {
        val msg = container.deviceControlManager.adjustVolume(direction)
        viewModelScope.launch {
            container.repository.logAudit("تحكم بالصوت", msg)
            refreshSystemStatus()
        }
    }

    fun setBrightness(percent: Int) {
        val res = container.deviceControlManager.setBrightnessPercent(percent)
        res.onFailure { _transientNotice.value = it.message }
        refreshSystemStatus()
    }

    fun setRingerMode(mode: Int) {
        val res = container.deviceControlManager.setRingerMode(mode)
        _transientNotice.value = res.getOrElse { it.message ?: "تعذر تغيير وضع الرنين." }
        refreshSystemStatus()
    }

    fun launchApp(app: LaunchableApp) {
        val ok = container.deviceControlManager.launchAppByPackage(app.packageName, app.label)
        viewModelScope.launch {
            if (ok) container.repository.logAudit("تشغيل تطبيق", app.label)
            else _transientNotice.value = "تعذر فتح ${app.label}."
        }
    }

    fun openWifiPanel() = container.deviceControlManager.openWifiPanel()
    fun openBluetoothSettings() = container.deviceControlManager.openBluetoothSettings()
    fun openAccessibilitySettings() = container.deviceControlManager.openAccessibilitySettings()
    fun openNotificationListenerSettings() = container.deviceControlManager.openNotificationListenerSettings()
    fun openOverlaySettings() = container.deviceControlManager.openOverlaySettings()
    fun requestIgnoreBatteryOpt() = container.deviceControlManager.requestIgnoreBatteryOptimizations()
    fun openWriteSettings() = container.deviceControlManager.openWriteSettingsScreen()
    fun openDndPolicySettings() = container.deviceControlManager.openDndPolicySettings()
    fun openVoiceInputSettings() = container.deviceControlManager.openVoiceInputSettings()

    fun setQuickAlarm(hour: Int, minute: Int) {
        val ok = container.deviceControlManager.setAlarm(hour, minute)
        _transientNotice.value = if (ok) "تم تجهيز منبه الساعة $hour:${minute.toString().padStart(2, '0')}" else "تعذر فتح المنبه."
    }

    // Accessibility Quick Actions
    fun readScreenWithAccessibility() {
        val summary = AccessibilityBridge.readVisibleScreenSummary()
            ?: "خدمة إمكانية الوصول غير مفعّلة حالياً."
        viewModelScope.launch {
            container.repository.logAudit("إمكانية الوصول", "قراءة نص الشاشة يدوياً")
            _transientNotice.value = summary.take(160)
            controller.speakIfEnabled(summary)
        }
    }

    fun performAccessibilityBack() {
        val ok = AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        _transientNotice.value = if (ok) "تم تنفيذ الرجوع." else "فعّلي خدمة إمكانية الوصول أولاً."
    }

    fun performAccessibilityHome() {
        val ok = AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        _transientNotice.value = if (ok) "تم الانتقال للرئيسية." else "فعّلي خدمة إمكانية الوصول أولاً."
    }

    fun lockScreenNow() {
        val ok = AccessibilityBridge.lockScreen()
        _transientNotice.value = if (ok) "تم قفل الشاشة." else "فعّلي خدمة إمكانية الوصول لقفل الشاشة."
    }

    fun takeScreenshotNow() {
        val ok = AccessibilityBridge.takeScreenshot()
        _transientNotice.value = if (ok) "تم أخذ لقطة شاشة." else "فعّلي خدمة إمكانية الوصول لأخذ لقطة شاشة."
    }

    fun readNotificationsAloud() {
        val msg = controller.buildNotificationsSpeech()
        viewModelScope.launch {
            container.repository.logAudit("قراءة الإشعارات", msg.take(60))
            controller.speakIfEnabled(msg)
            _transientNotice.value = msg
        }
    }

    fun clearNotificationsMemory() {
        NotificationStore.clear()
        _transientNotice.value = "تم مسح الإشعارات من الذاكرة المؤقتة."
    }

    // Notes
    fun addNote(content: String) {
        if (content.isBlank()) return
        viewModelScope.launch {
            container.repository.addNote(content)
            container.repository.logAudit("ملاحظة محلية", content.trim())
        }
    }

    fun toggleNoteDone(note: NoteItem) {
        viewModelScope.launch { container.repository.toggleNoteDone(note.id, !note.isDone) }
    }

    fun deleteNote(noteId: Long) {
        viewModelScope.launch { container.repository.deleteNote(noteId) }
    }

    // Preferences & Privacy
    fun setOfflineOnlyMode(enabled: Boolean) = controller.setOfflineOnlyMode(enabled)
    fun setMicEnabled(enabled: Boolean) = controller.setMicEnabled(enabled)

    fun setWakeWordEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled && !preferences.value.micEnabled) {
                _transientNotice.value = "فعّلي الميكروفون أولاً لتشغيل كلمة النداء."
                return@launch
            }
            container.preferencesRepository.setWakeWordEnabled(enabled)
            container.repository.logAudit("كلمة النداء", if (enabled) "تفعيل الاستماع لـ «يا سنان»" else "إيقاف كلمة النداء")
        }
    }

    fun toggleForegroundService(enable: Boolean) {
        refreshSystemStatus()
        viewModelScope.launch {
            if (enable) {
                if (!preferences.value.micEnabled || !_systemStatus.value.micPermissionGranted) {
                    _transientNotice.value = "يلزم تفعيل الميكروفون ومنح الإذن لتشغيل الخدمة بالخلفية."
                    return@launch
                }
                SananForegroundService.start(appContext)
                container.preferencesRepository.setForegroundServiceEnabled(true)
                container.repository.logAudit("خدمة الخلفية", "بدء Foreground Service مع WakeLock للشاشة المقفلة")
            } else {
                SananForegroundService.stop(appContext)
                container.preferencesRepository.setForegroundServiceEnabled(false)
                container.repository.logAudit("خدمة الخلفية", "إيقاف Foreground Service")
            }
        }
    }

    fun setTtsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setTtsEnabled(enabled)
            if (!enabled) container.ttsEngine.stop()
        }
    }

    fun setTtsPitch(pitch: Float) {
        viewModelScope.launch { container.preferencesRepository.setTtsPitch(pitch) }
    }

    fun setTtsRate(rate: Float) {
        viewModelScope.launch { container.preferencesRepository.setTtsRate(rate) }
    }

    fun testSyrianVoice() {
        container.ttsEngine.speak("أهلين وسهلين! أنا سنان الذكية، هلأ مربوطة بجيميناي لأفهم كل حكيك وأتحكم بهاتفك بأمان.")
    }

    fun stopSpeaking() {
        container.ttsEngine.stop()
    }

    fun clearAllData() {
        viewModelScope.launch {
            container.repository.clearAllUserData()
            NotificationStore.clear()
            seedWelcomeIfEmpty()
            _transientNotice.value = "تم مسح جميع المحادثات والملاحظات وسجل الخصوصية محلياً."
        }
    }
}
