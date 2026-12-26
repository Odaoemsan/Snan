package com.example.ui

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.core.model.AiAgentAction
import com.example.core.model.AiAgentDecision
import com.example.core.model.AssistantPhase
import com.example.core.model.ChatMessage
import com.example.core.model.ContactMatch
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
import com.example.engine.LocalCommandResult
import com.example.services.AccessibilityBridge
import com.example.services.NotificationStore
import com.example.services.SananForegroundService
import com.example.services.ServiceStateBus
import com.example.voice.ArabicSpeechRecognizerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "SananViewModel"

class SananViewModel(
    application: Application,
    val container: AppContainer
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext

    private val speechRecognizer = ArabicSpeechRecognizerManager(
        context = appContext,
        onResult = { transcript -> handleRecognizedSpeech(transcript) },
        onError = { message ->
            _transientNotice.value = message
            SananForegroundService.notifyListening(appContext, false)
            _phase.value = idlePhaseForPrefs(preferences.value)
        }
    )

    val messages: StateFlow<List<ChatMessage>> = container.repository.messages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<NoteItem>> = container.repository.notes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLog: StateFlow<List<PrivacyAuditEntry>> = container.repository.auditLog
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<UserPreferences> = container.preferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val notifications: StateFlow<List<NotificationSummary>> = NotificationStore.notifications
    val lastForegroundPackage: StateFlow<String> = AccessibilityBridge.lastPackage
    val partialTranscript: StateFlow<String> = speechRecognizer.partialText
    val rmsLevel: StateFlow<Float> = speechRecognizer.rmsLevel

    private val _phase = MutableStateFlow(AssistantPhase.IDLE)
    val phase: StateFlow<AssistantPhase> = _phase.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    private val _contactResults = MutableStateFlow<List<ContactMatch>>(emptyList())
    val contactResults: StateFlow<List<ContactMatch>> = _contactResults.asStateFlow()

    private val _launchableApps = MutableStateFlow<List<LaunchableApp>>(emptyList())
    val launchableApps: StateFlow<List<LaunchableApp>> = _launchableApps.asStateFlow()

    private val _transientNotice = MutableStateFlow<String?>(null)
    val transientNotice: StateFlow<String?> = _transientNotice.asStateFlow()

    private val _systemStatus = MutableStateFlow(SystemStatus())
    val systemStatus: StateFlow<SystemStatus> = _systemStatus.asStateFlow()

    private var activeAiJob: Job? = null

    init {
        refreshSystemStatus()
        loadApps()
        observeVoiceState()
        seedWelcomeIfEmpty()
    }

    private fun observeVoiceState() {
        viewModelScope.launch {
            combine(
                container.ttsEngine.isReady,
                container.ttsEngine.activeVoiceLabel,
                container.ttsEngine.availableArabicVoices,
                container.ttsEngine.isSpeaking
            ) { ready, label, voices, speaking ->
                Triple(Triple(ready, label, voices), speaking, Unit)
            }.collect { (ttsInfo, speaking, _) ->
                _systemStatus.update {
                    it.copy(
                        ttsReady = ttsInfo.first,
                        activeVoiceLabel = ttsInfo.second,
                        activeArabicVoices = ttsInfo.third
                    )
                }
                if (speaking && _phase.value != AssistantPhase.LISTENING) {
                    _phase.value = AssistantPhase.SPEAKING
                } else if (!speaking && _phase.value == AssistantPhase.SPEAKING) {
                    _phase.value = idlePhaseForPrefs(preferences.value)
                }
            }
        }

        viewModelScope.launch {
            preferences.collect { prefs ->
                container.ttsEngine.applySettings(prefs.ttsPitch, prefs.ttsRate, prefs.selectedVoiceName)
                if (!prefs.micEnabled && speechRecognizer.isListening.value) {
                    speechRecognizer.stopListening()
                    SananForegroundService.notifyListening(appContext, false)
                }
                if (_phase.value == AssistantPhase.IDLE ||
                    _phase.value == AssistantPhase.WAKE_STANDBY ||
                    _phase.value == AssistantPhase.MIC_OFF
                ) {
                    _phase.value = idlePhaseForPrefs(prefs)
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
                speechRecognitionAvailable = speechRecognizer.isAvailable
            )
        }
    }

    fun clearNotice() {
        _transientNotice.value = null
    }

    fun triggerLockScreenWakeListen() {
        refreshSystemStatus()
        if (preferences.value.micEnabled && _systemStatus.value.micPermissionGranted) {
            container.ttsEngine.stop()
            _phase.value = AssistantPhase.LISTENING
            SananForegroundService.notifyListening(appContext, true)
            speechRecognizer.startListening(preferOffline = preferences.value.offlineOnlyMode)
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
        if (speechRecognizer.isListening.value) {
            speechRecognizer.stopListening()
            SananForegroundService.notifyListening(appContext, false)
            _phase.value = idlePhaseForPrefs(preferences.value)
        } else {
            container.ttsEngine.stop()
            _phase.value = AssistantPhase.LISTENING
            SananForegroundService.notifyListening(appContext, true)
            speechRecognizer.startListening(preferOffline = preferences.value.offlineOnlyMode)
        }
    }

    fun simulateWakeWordTest() {
        ServiceStateBus.recordWakeWordHit()
        viewModelScope.launch {
            container.repository.logAudit("كلمة النداء", "تم اختبار النداء المحلي: يا سنان")
            val greeting = "أهلين! سمعتك قلتي «يا سنان»، تفضلي شو بتأمري؟"
            container.repository.addMessage(MessageSender.USER, "يا سنان", ProcessingSource.LOCAL_OFFLINE)
            container.repository.addMessage(MessageSender.SANAN, greeting, ProcessingSource.LOCAL_OFFLINE)
            speakIfEnabled(greeting)
        }
    }

    private fun handleRecognizedSpeech(transcript: String) {
        SananForegroundService.notifyListening(appContext, false)
        val hasWakeWord = container.wakeWordDetector.containsWakeWord(transcript)
        val commandText = if (hasWakeWord) {
            ServiceStateBus.recordWakeWordHit()
            container.wakeWordDetector.stripWakeWord(transcript)
        } else {
            transcript
        }

        if (commandText.isBlank() && hasWakeWord) {
            simulateWakeWordTest()
            return
        }
        submitUserText(commandText.ifBlank { transcript })
    }

    fun submitUserText(rawText: String) {
        val cleaned = rawText.trim()
        if (cleaned.isBlank()) return

        activeAiJob?.cancel()
        container.ttsEngine.stop()
        refreshSystemStatus()

        val prefs = preferences.value
        val online = container.deviceControlManager.isOnline()

        viewModelScope.launch {
            container.repository.addMessage(MessageSender.USER, cleaned, ProcessingSource.LOCAL_OFFLINE)

            // Instant privacy kill-switches always run locally first
            val quickLocal = container.localCommandEngine.tryHandle(cleaned)
            if (quickLocal is LocalCommandResult.DisableMic || quickLocal is LocalCommandResult.EnableOfflineMode) {
                applyLocalResult(quickLocal)
                return@launch
            }

            // When online & hybrid mode is ON, let Gemini AI understand ANY natural Syrian speech and route actions!
            if (!prefs.offlineOnlyMode && online) {
                runGeminiAgent(cleaned, fallbackLocal = quickLocal)
            } else {
                if (quickLocal !is LocalCommandResult.NotHandled) {
                    applyLocalResult(quickLocal)
                } else {
                    val msg = if (prefs.offlineOnlyMode) {
                        "وضع عدم الاتصال مفعّل، فما اتصلت بـ Gemini. جربي أوامر الجهاز المحلية أو طفي الوضع للذكاء الكامل."
                    } else {
                        "ما في اتصال بالإنترنت هلأ لأسأل Gemini، بس كل أوامر الجهاز المحلية شغّالة."
                    }
                    container.repository.addMessage(MessageSender.SANAN, msg, ProcessingSource.LOCAL_OFFLINE)
                    speakIfEnabled(msg)
                }
            }
        }
    }

    private fun runGeminiAgent(userText: String, fallbackLocal: LocalCommandResult) {
        activeAiJob = viewModelScope.launch {
            _phase.value = AssistantPhase.THINKING
            val st = _systemStatus.value
            val deviceContext = "البطارية ${st.batteryPercent}%، الصوت ${st.volumePercent}%، السطوع ${st.brightnessPercent}%، وضع الرنين ${st.ringerModeLabel}، الفلاش ${if (st.flashlightOn) "شغال" else "مطفي"}، إمكانية الوصول ${if (st.accessibilityEnabled) "مفعلة" else "معطلة"}، قراءة الإشعارات ${if (st.notificationListenerEnabled) "مفعلة" else "معطلة"}."

            try {
                val decision = container.aiRepository.decideAgentAction(
                    userText = userText,
                    recentHistory = messages.value,
                    deviceContextSummary = deviceContext
                )
                executeAgentDecision(decision)
                _phase.value = idlePhaseForPrefs(preferences.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini agent failed, checking offline fallback", e)
                if (fallbackLocal !is LocalCommandResult.NotHandled) {
                    applyLocalResult(fallbackLocal)
                    _phase.value = idlePhaseForPrefs(preferences.value)
                } else {
                    val errMsg = "تعذر الاتصال بمحرك Gemini حالياً (${e.localizedMessage ?: "خطأ اتصال"}). جربي مرة تانية أو فعّلي الأوامر المحلية."
                    container.repository.addMessage(MessageSender.SANAN, errMsg, ProcessingSource.ERROR)
                    container.repository.logAudit("خطأ سحابي", e.localizedMessage ?: "فشل الطلب", isCloudCall = true)
                    _phase.value = AssistantPhase.ERROR
                }
            }
        }
    }

    private suspend fun executeAgentDecision(decision: AiAgentDecision) {
        val dm = container.deviceControlManager
        var finalReply = decision.replyAr
        var source = ProcessingSource.CLOUD_GEMINI
        var auditCat = "Gemini ذكي"
        var auditDetail = decision.action.name

        when (decision.action) {
            AiAgentAction.CHAT -> Unit

            AiAgentAction.FLASHLIGHT_ON -> {
                val res = dm.setFlashlight(true)
                finalReply = res.getOrElse { it.message ?: finalReply }
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.FLASHLIGHT_OFF -> {
                val res = dm.setFlashlight(false)
                finalReply = res.getOrElse { it.message ?: finalReply }
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.VOLUME_UP -> {
                dm.adjustVolume(AudioManager.ADJUST_RAISE)
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.VOLUME_DOWN -> {
                dm.adjustVolume(AudioManager.ADJUST_LOWER)
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.VOLUME_MUTE -> {
                dm.adjustVolume(AudioManager.ADJUST_MUTE)
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SET_VOLUME_PERCENT -> {
                if (decision.numberValue in 0..100) {
                    dm.setVolumePercent(decision.numberValue)
                    source = ProcessingSource.DEVICE_ACTION
                }
            }
            AiAgentAction.SET_BRIGHTNESS -> {
                val pct = if (decision.numberValue in 1..100) decision.numberValue else 40
                val res = dm.setBrightnessPercent(pct)
                finalReply = res.getOrElse { it.message ?: finalReply }
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SET_RINGER_NORMAL -> {
                val res = dm.setRingerMode(AudioManager.RINGER_MODE_NORMAL)
                finalReply = res.getOrElse { it.message ?: finalReply }
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SET_RINGER_VIBRATE -> {
                val res = dm.setRingerMode(AudioManager.RINGER_MODE_VIBRATE)
                finalReply = res.getOrElse { it.message ?: finalReply }
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SET_RINGER_SILENT -> {
                val res = dm.setRingerMode(AudioManager.RINGER_MODE_SILENT)
                finalReply = res.getOrElse { it.message ?: finalReply }
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.LAUNCH_APP -> {
                val res = dm.launchAppByKeyword(decision.targetText)
                finalReply = res.getOrElse { it.message ?: finalReply }
                source = ProcessingSource.DEVICE_ACTION
                auditDetail = "فتح تطبيق: ${decision.targetText}"
            }
            AiAgentAction.OPEN_CAMERA -> {
                val res = dm.openCamera()
                finalReply = res.getOrElse { it.message ?: finalReply }
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.OPEN_SETTINGS -> {
                dm.openSettingsScreen(android.provider.Settings.ACTION_SETTINGS)
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.OPEN_WIFI_PANEL -> {
                dm.openWifiPanel()
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.OPEN_BLUETOOTH -> {
                dm.openBluetoothSettings()
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SET_ALARM -> {
                val hour = if (decision.numberValue in 0..23) decision.numberValue else 7
                val min = decision.minuteValue.coerceIn(0, 59)
                val ok = dm.setAlarm(hour, min)
                if (!ok) finalReply = "ما قدرت أفتح تطبيق المنبه على جهازك."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SET_TIMER -> {
                val seconds = if (decision.numberValue >= 10) decision.numberValue else 60
                val ok = dm.setTimer(seconds)
                if (!ok) finalReply = "ما قدرت أفتح المؤقت على جهازك."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.WEB_SEARCH -> {
                if (decision.targetText.isNotBlank()) dm.webSearch(decision.targetText)
                source = ProcessingSource.DEVICE_ACTION
                auditDetail = "بحث ويب: ${decision.targetText}"
            }
            AiAgentAction.BATTERY_STATUS -> {
                val b = dm.getBatteryInfo()
                finalReply = "البطارية عندك ${b.percent} بالمية${if (b.isCharging) " وعم يشحن" else ""}."
            }
            AiAgentAction.TIME_NOW -> {
                val t = SimpleDateFormat("hh:mm a", Locale.forLanguageTag("ar-SY")).format(Date())
                finalReply = "الساعة هلأ $t."
            }
            AiAgentAction.DATE_TODAY -> {
                val d = SimpleDateFormat("EEEE، d MMMM yyyy", Locale.forLanguageTag("ar-SY")).format(Date())
                finalReply = "اليوم $d."
            }
            AiAgentAction.SAVE_NOTE -> {
                if (decision.targetText.isNotBlank()) {
                    container.repository.addNote(decision.targetText)
                }
                auditCat = "ملاحظة محلية"
                auditDetail = decision.targetText
            }
            AiAgentAction.SHOW_NOTES -> {
                val active = notes.value.filterNot { it.isDone }
                finalReply = if (active.isEmpty()) "ما عندك ملاحظات محفوظة هلأ."
                else "ملاحظاتك: " + active.take(4).joinToString("، ") { it.content }
            }
            AiAgentAction.READ_NOTIFICATIONS -> {
                finalReply = buildNotificationsSpeech()
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.READ_SCREEN -> {
                finalReply = AccessibilityBridge.readVisibleScreenSummary()
                    ?: "فعّلي خدمة إمكانية الوصول أولاً لأقدر اقرأ الشاشة."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SCREEN_CLICK_TEXT -> {
                val ok = if (AccessibilityBridge.isConnected.value) {
                    AccessibilityBridge.clickByText(decision.targetText)
                } else false
                finalReply = when {
                    !AccessibilityBridge.isConnected.value -> "لازم تفعّلي إذن إمكانية الوصول من تبويب الخصوصية لأقدر أكبس عالأزرار."
                    ok -> finalReply
                    else -> "ما لقيت زر باسم «${decision.targetText}» ظاهر عالشاشة هلأ."
                }
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SCREEN_SCROLL_DOWN -> {
                val ok = AccessibilityBridge.scroll(forward = true)
                if (!ok) finalReply = "تحتاج تفعيل خدمة إمكانية الوصول للتمرير."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SCREEN_SCROLL_UP -> {
                val ok = AccessibilityBridge.scroll(forward = false)
                if (!ok) finalReply = "تحتاج تفعيل خدمة إمكانية الوصول للتمرير."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SCREEN_BACK -> {
                val ok = AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                if (!ok) finalReply = "فعّلي خدمة إمكانية الوصول لتنفيذ الرجوع."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SCREEN_HOME -> {
                val ok = AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                if (!ok) finalReply = "فعّلي خدمة إمكانية الوصول لتنفيذ الرئيسية."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SCREEN_RECENTS -> {
                val ok = AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
                if (!ok) finalReply = "فعّلي خدمة إمكانية الوصول لعرض التطبيقات المفتوحة."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SCREEN_NOTIFICATIONS -> {
                val ok = AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                if (!ok) finalReply = "فعّلي خدمة إمكانية الوصول لفتح شريط الإشعارات."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SCREEN_QUICK_SETTINGS -> {
                val ok = AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
                if (!ok) finalReply = "فعّلي خدمة إمكانية الوصول لفتح الإعدادات السريعة."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.LOCK_SCREEN -> {
                val ok = AccessibilityBridge.lockScreen()
                if (!ok) finalReply = "لقفل الشاشة، فعّلي خدمة إمكانية الوصول لسنان (أندرويد 9 فأعلى)."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.TAKE_SCREENSHOT -> {
                val ok = AccessibilityBridge.takeScreenshot()
                if (!ok) finalReply = "لأخذ لقطة شاشة، فعّلي خدمة إمكانية الوصول لسنان."
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.CALL_CONTACT -> {
                finalReply = triggerContactConfirmation(decision.targetText, PendingActionType.CALL, "")
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SEND_SMS_CONTACT -> {
                finalReply = triggerContactConfirmation(decision.targetText, PendingActionType.SMS, decision.messageBody)
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.SEND_WHATSAPP_CONTACT -> {
                finalReply = triggerContactConfirmation(decision.targetText, PendingActionType.WHATSAPP, decision.messageBody)
                source = ProcessingSource.DEVICE_ACTION
            }
            AiAgentAction.DISABLE_MIC -> {
                setMicEnabled(false)
                source = ProcessingSource.LOCAL_OFFLINE
            }
            AiAgentAction.ENABLE_OFFLINE_MODE -> {
                setOfflineOnlyMode(true)
                source = ProcessingSource.LOCAL_OFFLINE
            }
        }

        container.repository.addMessage(MessageSender.SANAN, finalReply, source)
        container.repository.logAudit(auditCat, auditDetail, isCloudCall = true)
        refreshSystemStatus()
        speakIfEnabled(finalReply)
    }

    private fun triggerContactConfirmation(name: String, type: PendingActionType, body: String): String {
        if (!container.contactWorkflowManager.hasContactsPermission()) {
            return "لازم تمنحي إذن جهات الاتصال أولاً لأقدر دوّر على «$name»."
        }
        val first = container.contactWorkflowManager.searchContacts(name).firstOrNull()
            ?: return "ما لقيت رقم محفوظ باسم «$name»."
        _pendingConfirmation.value = PendingConfirmation(
            type = type,
            contactName = first.displayName,
            phoneNumber = first.phoneNumber,
            messageBody = body
        )
        return "لقيت ${first.displayName}. أكّديلي بالشاشة الظاهرة قبل ما نفّذ ${type.labelAr}."
    }

    private suspend fun applyLocalResult(local: LocalCommandResult) {
        when (local) {
            is LocalCommandResult.Handled -> {
                val src = if (local.isDeviceAction) ProcessingSource.DEVICE_ACTION else ProcessingSource.LOCAL_OFFLINE
                container.repository.addMessage(MessageSender.SANAN, local.replyAr, src)
                container.repository.logAudit(local.auditCategory, local.auditDetail, isCloudCall = false)
                refreshSystemStatus()
                speakIfEnabled(local.replyAr)
            }
            is LocalCommandResult.NeedsConfirmation -> {
                _pendingConfirmation.value = local.confirmation
                container.repository.addMessage(MessageSender.SANAN, local.replyAr, ProcessingSource.DEVICE_ACTION)
                container.repository.logAudit("تأكيد تواصل", "${local.confirmation.type.labelAr}: ${local.confirmation.contactName}")
                speakIfEnabled(local.replyAr)
            }
            is LocalCommandResult.SaveNote -> {
                container.repository.addNote(local.noteContent)
                container.repository.addMessage(MessageSender.SANAN, local.replyAr, ProcessingSource.LOCAL_OFFLINE)
                container.repository.logAudit("ملاحظة محلية", local.noteContent)
                speakIfEnabled(local.replyAr)
            }
            LocalCommandResult.DisableMic -> {
                setMicEnabled(false)
                val msg = "تمام، طفيتلك الميكروفون تماماً لحماية خصوصيتك."
                container.repository.addMessage(MessageSender.SANAN, msg, ProcessingSource.LOCAL_OFFLINE)
                container.repository.logAudit("الخصوصية", "إيقاف الميكروفون بأمر صوتي")
                speakIfEnabled(msg)
            }
            LocalCommandResult.EnableOfflineMode -> {
                setOfflineOnlyMode(true)
                val msg = "فعّلتلك وضع عدم الاتصال، هلأ كل شي بيشتغل محلياً عالجهاز فقط."
                container.repository.addMessage(MessageSender.SANAN, msg, ProcessingSource.LOCAL_OFFLINE)
                container.repository.logAudit("الخصوصية", "تفعيل وضع عدم الاتصال")
                speakIfEnabled(msg)
            }
            LocalCommandResult.ShowNotesRequest -> {
                val currentNotes = notes.value.filterNot { it.isDone }
                val reply = if (currentNotes.isEmpty()) "ما عندك ملاحظات محفوظة هلأ."
                else "عندك ${currentNotes.size} ملاحظات: " + currentNotes.take(4).joinToString("، ") { it.content }
                container.repository.addMessage(MessageSender.SANAN, reply, ProcessingSource.LOCAL_OFFLINE)
                speakIfEnabled(reply)
            }
            LocalCommandResult.NotHandled -> Unit
        }
    }

    private fun buildNotificationsSpeech(): String {
        if (!NotificationStore.isListenerConnected.value) {
            return "فعّلي إذن قراءة الإشعارات أولاً من تبويب الخصوصية."
        }
        val items = NotificationStore.notifications.value
        return if (items.isEmpty()) "ما في إشعارات جديدة هلأ."
        else "عندك ${items.size} إشعار. " + items.take(3).joinToString(" — ") {
            "من ${it.appName}: ${it.title} ${it.text.take(60)}"
        }
    }

    // Contact Confirmation Workflows
    fun confirmPendingAction(editedBody: String) {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        val updated = pending.copy(messageBody = editedBody.trim())
        val result = container.contactWorkflowManager.executeConfirmedAction(updated)
        viewModelScope.launch {
            val reply = result.getOrElse { it.message ?: "تعذر تنفيذ الإجراء." }
            container.repository.addMessage(MessageSender.SANAN, reply, ProcessingSource.DEVICE_ACTION)
            container.repository.logAudit("تنفيذ مؤكد", "${updated.type.labelAr}: ${updated.contactName}")
            speakIfEnabled(reply)
        }
    }

    fun cancelPendingAction() {
        val pending = _pendingConfirmation.value
        _pendingConfirmation.value = null
        if (pending != null) {
            viewModelScope.launch {
                container.repository.logAudit("إلغاء إجراء", "تم إلغاء ${pending.type.labelAr} لـ ${pending.contactName}")
                _transientNotice.value = "تمام، ألغيت الإجراء."
            }
        }
    }

    fun searchContacts(query: String) {
        refreshSystemStatus()
        if (!_systemStatus.value.contactsPermissionGranted) {
            _transientNotice.value = "يلزم منح إذن جهات الاتصال للبحث."
            return
        }
        _contactResults.value = container.contactWorkflowManager.searchContacts(query, limit = 10)
    }

    fun requestContactAction(contact: ContactMatch, type: PendingActionType, defaultBody: String = "") {
        _pendingConfirmation.value = PendingConfirmation(
            type = type,
            contactName = contact.displayName,
            phoneNumber = contact.phoneNumber,
            messageBody = defaultBody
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
            speakIfEnabled(summary)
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
        val msg = buildNotificationsSpeech()
        viewModelScope.launch {
            container.repository.logAudit("قراءة الإشعارات", msg.take(60))
            speakIfEnabled(msg)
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
    fun setOfflineOnlyMode(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setOfflineOnly(enabled)
            container.repository.logAudit("الخصوصية", if (enabled) "تفعيل وضع عدم الاتصال" else "تفعيل الذكاء الكامل (Gemini)")
        }
    }

    fun setMicEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setMicEnabled(enabled)
            if (!enabled) {
                speechRecognizer.stopListening()
                SananForegroundService.stop(appContext)
                container.preferencesRepository.setForegroundServiceEnabled(false)
                container.preferencesRepository.setWakeWordEnabled(false)
            }
            container.repository.logAudit("الخصوصية", if (enabled) "تفعيل الميكروفون" else "إغلاق الميكروفون")
        }
    }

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

    private fun speakIfEnabled(text: String) {
        if (preferences.value.ttsEnabled) container.ttsEngine.speak(text)
    }

    private fun idlePhaseForPrefs(prefs: UserPreferences): AssistantPhase = when {
        !prefs.micEnabled -> AssistantPhase.MIC_OFF
        prefs.wakeWordEnabled -> AssistantPhase.WAKE_STANDBY
        else -> AssistantPhase.IDLE
    }

    override fun onCleared() {
        activeAiJob?.cancel()
        speechRecognizer.release()
        container.ttsEngine.shutdown()
        super.onCleared()
    }
}
