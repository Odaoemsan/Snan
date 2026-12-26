package com.example.assistant

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.core.AppContainer
import com.example.core.model.AiAgentAction
import com.example.core.model.AiAgentDecision
import com.example.core.model.AssistantPhase
import com.example.core.model.MessageSender
import com.example.core.model.PendingActionType
import com.example.core.model.PendingConfirmation
import com.example.core.model.ProcessingSource
import com.example.core.model.UserPreferences
import com.example.engine.LocalCommandResult
import com.example.services.AccessibilityBridge
import com.example.services.NotificationStore
import com.example.services.SananForegroundService
import com.example.services.ServiceStateBus
import com.example.voice.ArabicSpeechRecognizerManager
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "AssistantController"
private const val ARMED_WINDOW_MS = 10_000L
private const val LOOP_STEP_MS = 600L
private const val MAX_SESSION_MS = 30_000L
private const val BACKGROUND_LAUNCH_HINT =
    "لحتى أفتح الشاشات وأنا بالخلفية، فعّل إذن «الظهور فوق التطبيقات» من تبويب الخصوصية."

private val ACTIVITY_ACTIONS = setOf(
    AiAgentAction.LAUNCH_APP, AiAgentAction.OPEN_CAMERA, AiAgentAction.OPEN_SETTINGS,
    AiAgentAction.OPEN_WIFI_PANEL, AiAgentAction.OPEN_BLUETOOTH, AiAgentAction.SET_ALARM,
    AiAgentAction.SET_TIMER, AiAgentAction.WEB_SEARCH
)

private val ACTIVITY_CATEGORIES = setOf("تشغيل تطبيق", "منبه", "إعدادات الاتصال")

/** Actions that expose private data or act on someone's behalf: refused while the phone is locked. */
private val LOCKED_BLOCKED_ACTIONS = setOf(
    AiAgentAction.READ_NOTIFICATIONS, AiAgentAction.READ_SCREEN, AiAgentAction.SHOW_NOTES,
    AiAgentAction.SCREEN_CLICK_TEXT, AiAgentAction.CALL_CONTACT, AiAgentAction.SEND_SMS_CONTACT,
    AiAgentAction.SEND_WHATSAPP_CONTACT
)
private const val LOCKED_REPLY = "الجهاز مقفول. افتح القفل أولاً وبعدين اطلب مني."

private val YES_WORDS = setOf("نعم", "اي", "ايه", "ايوا", "ايوه", "اكد", "تاكيد", "ابعت", "اتصل", "موافق")
private val NO_WORDS = setOf("لا", "لاء", "الغي", "الغاء", "وقف", "خلص", "بطل")

/**
 * App-wide assistant brain. It lives as long as the process, so the same logic serves both the
 * UI and the background [SananForegroundService].
 */
class AssistantController(
    private val appContext: Context,
    private val container: AppContainer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val recognizer = ArabicSpeechRecognizerManager(
        context = appContext,
        onResult = { alternatives -> handleRecognizedSpeech(alternatives) },
        onError = { code, message -> handleRecognizerError(code, message) }
    )

    val preferences: StateFlow<UserPreferences> = container.preferencesRepository.preferences
        .stateIn(scope, SharingStarted.Eagerly, UserPreferences())

    private val _phase = MutableStateFlow(AssistantPhase.IDLE)
    val phase: StateFlow<AssistantPhase> = _phase.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    val notice = MutableStateFlow<String?>(null)

    /** Set by MainActivity; a visible activity is always allowed to open other screens. */
    var isUiVisible = false

    private var commandJob: Job? = null
    private var loopJob: Job? = null
    private var armedUntil = 0L
    private var manualSession = false
    private var consecutiveErrors = 0
    private var sessionStartedAt = 0L

    init {
        scope.launch {
            container.ttsEngine.isSpeaking.collect { speaking ->
                if (speaking && _phase.value != AssistantPhase.LISTENING) {
                    _phase.value = AssistantPhase.SPEAKING
                } else if (!speaking && _phase.value == AssistantPhase.SPEAKING) {
                    _phase.value = idlePhase()
                }
            }
        }
        scope.launch {
            preferences.collect { prefs ->
                container.ttsEngine.applySettings(prefs.ttsPitch, prefs.ttsRate, prefs.selectedVoiceName)
                if (!prefs.micEnabled) recognizer.stopListening()
                if (_phase.value == AssistantPhase.IDLE ||
                    _phase.value == AssistantPhase.WAKE_STANDBY ||
                    _phase.value == AssistantPhase.MIC_OFF
                ) {
                    _phase.value = idlePhase(prefs)
                }
            }
        }
    }

    // ---------------- Listening ----------------

    /** Continuous listening for the wake word. Called by the foreground service. */
    fun startBackgroundListening() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive) {
                val prefs = container.preferencesRepository.preferences.first()
                val now = System.currentTimeMillis()
                when {
                    !prefs.micEnabled || !hasMicPermission() || (ServiceStateBus.isPaused.value && !manualSession) ->
                        recognizer.stopListening()
                    recognizer.isBusy ->
                        if (now - sessionStartedAt > MAX_SESSION_MS) {
                            manualSession = false
                            recognizer.stopListening()
                        }
                    // Never listen while speaking or working, so Sanan does not hear herself.
                    !container.ttsEngine.isSpeaking.value && commandJob?.isActive != true -> {
                        // Back off when the recognizer keeps failing (busy, no network...).
                        if (consecutiveErrors > 2) delay(minOf(consecutiveErrors, 10) * 1000L)
                        if (!recognizer.isBusy && !ServiceStateBus.isPaused.value) {
                            sessionStartedAt = System.currentTimeMillis()
                            _phase.value = if (isArmed()) AssistantPhase.LISTENING else AssistantPhase.WAKE_STANDBY
                            recognizer.startListening(preferOffline = prefs.offlineOnlyMode)
                        }
                    }
                }
                delay(LOOP_STEP_MS)
            }
        }
    }

    fun stopBackgroundListening() {
        loopJob?.cancel()
        loopJob = null
        armedUntil = 0L
        recognizer.stopListening()
        _phase.value = idlePhase()
    }

    /** One-shot listening (orb button / notification action): no wake word needed. */
    fun listenNow() {
        if (!preferences.value.micEnabled || !hasMicPermission()) return
        container.ttsEngine.stop()
        recognizer.stopListening()
        manualSession = true
        sessionStartedAt = System.currentTimeMillis()
        armedUntil = System.currentTimeMillis() + ARMED_WINDOW_MS
        _phase.value = AssistantPhase.LISTENING
        SananForegroundService.notifyListening(appContext, true)
        recognizer.startListening(preferOffline = preferences.value.offlineOnlyMode)
    }

    fun toggleListening() {
        if (manualSession && recognizer.isBusy) {
            manualSession = false
            armedUntil = 0L
            recognizer.stopListening()
            SananForegroundService.notifyListening(appContext, false)
            _phase.value = idlePhase()
        } else {
            listenNow()
        }
    }

    private fun isArmed() = System.currentTimeMillis() < armedUntil

    private fun expectVoiceAnswer() {
        armedUntil = System.currentTimeMillis() + ARMED_WINDOW_MS * 2
    }

    private fun handleRecognizerError(code: Int, message: String) {
        val wasManual = manualSession
        manualSession = false
        SananForegroundService.notifyListening(appContext, false)
        val silence = code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        consecutiveErrors = if (silence) 0 else consecutiveErrors + 1
        // The background loop restarts constantly; only report errors the user asked to see.
        if (wasManual) notice.value = message
        _phase.value = idlePhase()
    }

    private fun handleRecognizedSpeech(alternatives: List<String>) {
        consecutiveErrors = 0
        SananForegroundService.notifyListening(appContext, false)
        val wake = container.wakeWordDetector
        val needsWakeWord = !manualSession && loopJob?.isActive == true && !isArmed()
        manualSession = false

        val withWakeWord = alternatives.firstOrNull { wake.containsWakeWord(it) }
        if (needsWakeWord && withWakeWord == null) return // ordinary talk nearby: ignore, send nothing

        val heard = withWakeWord ?: alternatives.first()
        val command = if (withWakeWord != null) {
            ServiceStateBus.recordWakeWordHit()
            wake.stripWakeWord(heard)
        } else {
            heard
        }

        if (command.isBlank()) {
            greetAfterWakeWord()
            return
        }
        armedUntil = 0L
        submitUserText(command, alternatives.filter { it != heard }.map { wake.stripWakeWord(it) })
    }

    fun greetAfterWakeWord() {
        armedUntil = System.currentTimeMillis() + ARMED_WINDOW_MS
        scope.launch {
            val greeting = "نعم، تفضل."
            container.repository.addMessage(MessageSender.USER, "يا سنان", ProcessingSource.LOCAL_OFFLINE)
            container.repository.addMessage(MessageSender.SANAN, greeting, ProcessingSource.LOCAL_OFFLINE)
            speakIfEnabled(greeting)
        }
    }

    // ---------------- Commands ----------------

    fun submitUserText(rawText: String, alternatives: List<String> = emptyList()) {
        val cleaned = rawText.trim()
        if (cleaned.isBlank()) return

        commandJob?.cancel()
        container.ttsEngine.stop()

        commandJob = scope.launch {
            container.repository.addMessage(MessageSender.USER, cleaned, ProcessingSource.LOCAL_OFFLINE)

            if (_pendingConfirmation.value != null && answerConfirmation(cleaned)) return@launch

            // Privacy kill-switches always run locally first. They have no other side effects.
            val privacy = container.localCommandEngine.tryPrivacyCommand(cleaned)
            if (privacy != null) {
                applyLocalResult(privacy)
                return@launch
            }

            val prefs = container.preferencesRepository.preferences.first()
            val cloudReady = FirebaseApp.getApps(appContext).isNotEmpty()
            if (!prefs.offlineOnlyMode && cloudReady && container.deviceControlManager.isOnline()) {
                runGeminiAgent(cleaned, alternatives)
            } else {
                val reason = when {
                    prefs.offlineOnlyMode -> "وضع عدم الاتصال مفعّل، فما اتصلت بـ Gemini."
                    !cloudReady -> "Gemini لسا مو مربوط: ملف google-services.json ناقص من التطبيق."
                    else -> "ما في اتصال بالإنترنت هلأ."
                }
                runLocally(cleaned, orReply = reason)
            }
        }
    }

    /** Runs the offline parser. It acts immediately, so call it only when Gemini is not going to act. */
    private suspend fun runLocally(text: String, orReply: String) {
        val result = container.localCommandEngine.tryHandle(text)
        val sensitive = result is LocalCommandResult.NeedsConfirmation ||
            result is LocalCommandResult.ShowNotesRequest ||
            (result is LocalCommandResult.Handled &&
                (result.auditCategory == "قراءة الإشعارات" || result.auditCategory == "إمكانية الوصول"))
        when {
            sensitive && isDeviceLocked() -> say(LOCKED_REPLY, ProcessingSource.DEVICE_ACTION)
            result is LocalCommandResult.NotHandled -> say(orReply, ProcessingSource.LOCAL_OFFLINE)
            result is LocalCommandResult.Handled && result.auditCategory in ACTIVITY_CATEGORIES &&
                !canOpenActivities() -> say(BACKGROUND_LAUNCH_HINT, ProcessingSource.DEVICE_ACTION)
            else -> applyLocalResult(result)
        }
    }

    private suspend fun runGeminiAgent(userText: String, alternatives: List<String>) {
        _phase.value = AssistantPhase.THINKING
        val dm = container.deviceControlManager
        val deviceContext = "البطارية ${dm.getBatteryInfo().percent}%، الصوت ${dm.getVolumePercent()}%، السطوع ${dm.getBrightnessPercent()}%، وضع الرنين ${dm.getRingerModeLabel()}، الفلاش ${if (dm.isFlashlightOn()) "شغال" else "مطفي"}، إمكانية الوصول ${if (AccessibilityBridge.isConnected.value) "مفعلة" else "معطلة"}، قراءة الإشعارات ${if (NotificationStore.isListenerConnected.value) "مفعلة" else "معطلة"}."

        val decision = try {
            container.aiRepository.decideAgentAction(
                userText = userText,
                alternatives = alternatives,
                recentHistory = container.repository.messages.first(),
                deviceContextSummary = deviceContext
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini agent failed, trying offline parser", e)
            container.repository.logAudit("خطأ سحابي", e.localizedMessage ?: "فشل الطلب", isCloudCall = true)
            runLocally(userText, orReply = "تعذر الاتصال بـ Gemini هلأ، جرب مرة تانية.")
            _phase.value = idlePhase()
            return
        }

        if (decision.action in LOCKED_BLOCKED_ACTIONS && isDeviceLocked()) {
            say(LOCKED_REPLY, ProcessingSource.DEVICE_ACTION)
        } else {
            executeAgentDecision(decision)
        }
        _phase.value = idlePhase()
    }

    private suspend fun say(text: String, source: ProcessingSource) {
        container.repository.addMessage(MessageSender.SANAN, text, source)
        speakIfEnabled(text)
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
                val active = container.repository.notes.first().filterNot { it.isDone }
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

        if (decision.action in ACTIVITY_ACTIONS && !canOpenActivities()) {
            finalReply = BACKGROUND_LAUNCH_HINT
        }

        container.repository.addMessage(MessageSender.SANAN, finalReply, source)
        container.repository.logAudit(auditCat, auditDetail, isCloudCall = true)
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
        expectVoiceAnswer()
        return "لقيت ${first.displayName}. قول «نعم» لنفّذ ${type.labelAr} أو «لا» للإلغاء."
    }

    private suspend fun applyLocalResult(local: LocalCommandResult) {
        when (local) {
            is LocalCommandResult.Handled -> {
                val src = if (local.isDeviceAction) ProcessingSource.DEVICE_ACTION else ProcessingSource.LOCAL_OFFLINE
                container.repository.addMessage(MessageSender.SANAN, local.replyAr, src)
                container.repository.logAudit(local.auditCategory, local.auditDetail, isCloudCall = false)
                        speakIfEnabled(local.replyAr)
            }
            is LocalCommandResult.NeedsConfirmation -> {
                _pendingConfirmation.value = local.confirmation
                expectVoiceAnswer()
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
                val currentNotes = container.repository.notes.first().filterNot { it.isDone }
                val reply = if (currentNotes.isEmpty()) "ما عندك ملاحظات محفوظة هلأ."
                else "عندك ${currentNotes.size} ملاحظات: " + currentNotes.take(4).joinToString("، ") { it.content }
                container.repository.addMessage(MessageSender.SANAN, reply, ProcessingSource.LOCAL_OFFLINE)
                speakIfEnabled(reply)
            }
            LocalCommandResult.NotHandled -> Unit
        }
    }

    fun buildNotificationsSpeech(): String {
        if (!NotificationStore.isListenerConnected.value) {
            return "فعّلي إذن قراءة الإشعارات أولاً من تبويب الخصوصية."
        }
        val items = NotificationStore.notifications.value
        return if (items.isEmpty()) "ما في إشعارات جديدة هلأ."
        else "عندك ${items.size} إشعار. " + items.take(3).joinToString(" — ") {
            "من ${it.appName}: ${it.title} ${it.text.take(60)}"
        }
    }

    // ---------------- Contact confirmation ----------------

    private fun answerConfirmation(text: String): Boolean {
        val word = text.replace(Regex("[ًٌٍَُِّْ؟!،,.]"), "")
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').trim()
        return when (word) {
            in YES_WORDS -> {
                if (isDeviceLocked()) {
                    scope.launch { say(LOCKED_REPLY, ProcessingSource.DEVICE_ACTION) }
                } else {
                    confirmPendingAction(_pendingConfirmation.value?.messageBody.orEmpty())
                }
                true
            }
            in NO_WORDS -> {
                cancelPendingAction()
                true
            }
            else -> false
        }
    }

    fun requestConfirmation(confirmation: PendingConfirmation) {
        _pendingConfirmation.value = confirmation
    }

    fun confirmPendingAction(editedBody: String) {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        val updated = pending.copy(messageBody = editedBody.trim())
        scope.launch {
            val reply = if (canOpenActivities()) {
                container.contactWorkflowManager.executeConfirmedAction(updated)
                    .getOrElse { it.message ?: "تعذر تنفيذ الإجراء." }
            } else {
                BACKGROUND_LAUNCH_HINT
            }
            container.repository.addMessage(MessageSender.SANAN, reply, ProcessingSource.DEVICE_ACTION)
            container.repository.logAudit("تنفيذ مؤكد", "${updated.type.labelAr}: ${updated.contactName}")
            speakIfEnabled(reply)
        }
    }

    fun cancelPendingAction() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        scope.launch {
            container.repository.logAudit("إلغاء إجراء", "تم إلغاء ${pending.type.labelAr} لـ ${pending.contactName}")
            notice.value = "تمام، ألغيت الإجراء."
        }
    }

    // ---------------- Settings ----------------

    fun setMicEnabled(enabled: Boolean) {
        scope.launch {
            container.preferencesRepository.setMicEnabled(enabled)
            if (!enabled) {
                recognizer.stopListening()
                SananForegroundService.stop(appContext)
                container.preferencesRepository.setForegroundServiceEnabled(false)
                container.preferencesRepository.setWakeWordEnabled(false)
            }
            container.repository.logAudit("الخصوصية", if (enabled) "تفعيل الميكروفون" else "إغلاق الميكروفون")
        }
    }

    fun setOfflineOnlyMode(enabled: Boolean) {
        scope.launch {
            container.preferencesRepository.setOfflineOnly(enabled)
            container.repository.logAudit("الخصوصية", if (enabled) "تفعيل وضع عدم الاتصال" else "تفعيل الذكاء الكامل (Gemini)")
        }
    }

    // ---------------- Helpers ----------------

    fun speakIfEnabled(text: String) {
        if (preferences.value.ttsEnabled) container.ttsEngine.speak(text)
    }

    private fun hasMicPermission() = ContextCompat.checkSelfPermission(
        appContext, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    private fun isDeviceLocked() =
        appContext.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun canOpenActivities() = isUiVisible || Settings.canDrawOverlays(appContext)

    private fun idlePhase(prefs: UserPreferences = preferences.value): AssistantPhase = when {
        !prefs.micEnabled -> AssistantPhase.MIC_OFF
        loopJob?.isActive == true -> AssistantPhase.WAKE_STANDBY
        else -> AssistantPhase.IDLE
    }
}
