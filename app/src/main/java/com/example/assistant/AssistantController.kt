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
import com.example.core.model.AiAgentStep
import com.example.core.model.AssistantPhase
import com.example.core.model.GeminiConnectionState
import com.example.core.model.MessageSender
import com.example.core.model.PendingActionType
import com.example.core.model.PendingConfirmation
import com.example.core.model.ProcessingSource
import com.example.core.model.UserPreferences
import com.example.device.DeviceControlManager
import com.example.engine.LocalCommandResult
import com.example.services.AccessibilityBridge
import com.example.services.NotificationStore
import com.example.services.SananForegroundService
import com.example.services.ServiceStateBus
import com.example.voice.ArabicSpeechRecognizerManager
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

    private val _geminiState = MutableStateFlow<GeminiConnectionState>(GeminiConnectionState.Idle)
    val geminiState: StateFlow<GeminiConnectionState> = _geminiState.asStateFlow()

    private val _continuousConversation = MutableStateFlow(false)
    val continuousConversation: StateFlow<Boolean> = _continuousConversation.asStateFlow()

    private val _lastActionTimestamp = MutableStateFlow(0L)
    val lastActionTimestamp: StateFlow<Long> = _lastActionTimestamp.asStateFlow()

    /** Set by MainActivity; a visible activity is always allowed to open other screens. */
    var isUiVisible = false

    private var commandJob: Job? = null
    private var loopJob: Job? = null
    private var armedUntil = 0L
    private var manualSession = false
    private var consecutiveErrors = 0
    private var sessionStartedAt = 0L

    init {
        container.ttsEngine.setOnSpeechFinishedListener {
            if (_continuousConversation.value &&
                loopJob?.isActive != true &&
                preferences.value.micEnabled &&
                hasMicPermission()
            ) {
                scope.launch {
                    delay(400L)
                    if (_continuousConversation.value &&
                        loopJob?.isActive != true &&
                        !recognizer.isBusy &&
                        _pendingConfirmation.value == null
                    ) {
                        listenNow()
                    }
                }
            }
        }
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
            val cloudReady = container.aiRepository.isConfigured
            if (!prefs.offlineOnlyMode && cloudReady && container.deviceControlManager.isOnline()) {
                runGeminiAgent(cleaned, alternatives)
            } else {
                val reason = when {
                    prefs.offlineOnlyMode -> "وضع عدم الاتصال مفعّل، فما اتصلت بـ Gemini."
                    !cloudReady -> "Gemini لسا مو مربوط: مفتاح GEMINI_API_KEY غير مضاف في هذه النسخة."
                    else -> "ما في اتصال بالإنترنت هلأ."
                }
                runLocally(cleaned, orReply = reason)
            }
        }
    }

    /** Runs the offline parser. It acts immediately, so call it only when Gemini is not going to act. */
    private suspend fun runLocally(
        text: String,
        orReply: String,
        orSource: ProcessingSource = ProcessingSource.LOCAL_OFFLINE
    ) {
        val result = container.localCommandEngine.tryHandle(text)
        val sensitive = result is LocalCommandResult.NeedsConfirmation ||
            result is LocalCommandResult.ShowNotesRequest ||
            (result is LocalCommandResult.Handled &&
                (result.auditCategory == "قراءة الإشعارات" || result.auditCategory == "إمكانية الوصول"))
        when {
            sensitive && isDeviceLocked() -> say(LOCKED_REPLY, ProcessingSource.DEVICE_ACTION)
            result is LocalCommandResult.NotHandled -> say(orReply, orSource)
            result is LocalCommandResult.Handled && result.auditCategory in ACTIVITY_CATEGORIES &&
                !canOpenActivities() -> say(BACKGROUND_LAUNCH_HINT, ProcessingSource.DEVICE_ACTION)
            else -> applyLocalResult(result)
        }
    }

    private suspend fun runGeminiAgent(userText: String, alternatives: List<String>) {
        _phase.value = AssistantPhase.THINKING
        _geminiState.value = GeminiConnectionState.Checking
        val startMs = System.currentTimeMillis()
        val dm = container.deviceControlManager
        val deviceContext = "البطارية ${dm.getBatteryInfo().percent}%، الصوت ${dm.getVolumePercent()}%، السطوع ${dm.getBrightnessPercent()}%، وضع الرنين ${dm.getRingerModeLabel()}، الفلاش ${if (dm.isFlashlightOn()) "شغال" else "مطفي"}، إمكانية الوصول ${if (AccessibilityBridge.isConnected.value) "مفعلة" else "معطلة"}، قراءة الإشعارات ${if (NotificationStore.isListenerConnected.value) "مفعلة" else "معطلة"}."
        val screenContext = if (AccessibilityBridge.isConnected.value &&
            !isDeviceLocked() &&
            shouldAttachScreenContext(userText)
        ) {
            AccessibilityBridge.readVisibleScreenSummary()
        } else null
        val promptText = if (alternatives.isNotEmpty()) {
            "$userText\n(بدائل صوتية محتملة: ${alternatives.joinToString(" | ")})"
        } else {
            userText
        }

        val decision = try {
            container.aiRepository.decideMultiAction(
                userText = promptText,
                recentHistory = container.repository.messages.first(),
                deviceContextSummary = deviceContext,
                screenContext = screenContext
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini agent failed, trying offline parser", e)
            val errDetail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            _geminiState.value = GeminiConnectionState.Error(errDetail)
            container.repository.logAudit("خطأ سحابي", errDetail, isCloudCall = true)
            runLocally(
                text = userText,
                orReply = "تعذر الاتصال بمحرك Gemini حالياً ($errDetail). جرب مرة تانية.",
                orSource = ProcessingSource.ERROR
            )
            _phase.value = AssistantPhase.ERROR
            return
        }

        val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        _geminiState.value = GeminiConnectionState.Connected(latencyMs, decision.replyAr.take(60))
        executeAgentDecision(decision)
        _lastActionTimestamp.value = System.currentTimeMillis()
        _phase.value = idlePhase()
    }

    private fun shouldAttachScreenContext(text: String): Boolean {
        val keywords = listOf("شاش", "شايف", "مكتوب", "اكبس", "اضغط", "زر", "هون", "تطبيق", "رساله", "اقرا", "اقرأ", "شو هاد")
        val lower = text.lowercase()
        return keywords.any { it in lower }
    }

    fun toggleContinuousConversation() {
        val next = !_continuousConversation.value
        _continuousConversation.value = next
        notice.value = if (next) {
            "تم تفعيل الحوار المتواصل: رح أسمعك تلقائياً بعد ما خلص حكي."
        } else {
            "تم إيقاف الحوار المتواصل."
        }
    }

    fun testGeminiConnection() {
        scope.launch {
            val prefs = container.preferencesRepository.preferences.first()
            if (prefs.offlineOnlyMode) {
                _geminiState.value = GeminiConnectionState.OfflineBlocked("وضع عدم الاتصال مفعّل")
                notice.value = "طفي وضع عدم الاتصال من الخصوصية أولاً لتفحص Gemini."
                return@launch
            }
            if (!container.aiRepository.isConfigured) {
                val msg = "مفتاح GEMINI_API_KEY غير مضاف في هذه النسخة (أضفه في Secrets ثم أعد البناء)."
                _geminiState.value = GeminiConnectionState.Error(msg)
                notice.value = msg
                return@launch
            }
            if (!container.deviceControlManager.isOnline()) {
                _geminiState.value = GeminiConnectionState.OfflineBlocked("لا يوجد إنترنت")
                notice.value = "ما في اتصال بالإنترنت حالياً."
                return@launch
            }
            _geminiState.value = GeminiConnectionState.Checking
            try {
                val (latencyMs, reply) = container.aiRepository.testLiveConnection()
                _geminiState.value = GeminiConnectionState.Connected(latencyMs, reply)
                container.repository.addMessage(
                    MessageSender.SANAN,
                    "$reply (تم التحقق من اتصال Gemini خلال $latencyMs مللي ثانية)",
                    ProcessingSource.CLOUD_GEMINI
                )
                container.repository.logAudit("فحص Gemini", "متصل خلال ${latencyMs}ms", isCloudCall = true)
                speakIfEnabled(reply)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini live ping failed", e)
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                _geminiState.value = GeminiConnectionState.Error(msg)
                notice.value = "فشل الاتصال بـ Gemini: $msg"
                container.repository.logAudit("خطأ فحص Gemini", msg, isCloudCall = true)
            }
        }
    }

    private suspend fun say(text: String, source: ProcessingSource) {
        container.repository.addMessage(MessageSender.SANAN, text, source)
        speakIfEnabled(text)
    }

    private suspend fun executeAgentDecision(decision: AiAgentDecision) {
        val dm = container.deviceControlManager
        val notesAndOverrides = mutableListOf<String>()
        var executedAnyDeviceAction = false

        for (step in decision.steps) {
            if (step.action in LOCKED_BLOCKED_ACTIONS && isDeviceLocked()) {
                notesAndOverrides.add(LOCKED_REPLY)
                executedAnyDeviceAction = true
                continue
            }
            if (step.action in ACTIVITY_ACTIONS && !canOpenActivities()) {
                notesAndOverrides.add(BACKGROUND_LAUNCH_HINT)
                executedAnyDeviceAction = true
                continue
            }
            val stepOverride = executeSingleStep(step, dm)
            executedAnyDeviceAction = true
            if (!stepOverride.isNullOrBlank()) {
                notesAndOverrides.add(stepOverride)
            }
        }

        val finalReply = if (notesAndOverrides.isEmpty()) {
            decision.replyAr
        } else {
            (listOf(decision.replyAr) + notesAndOverrides).joinToString(separator = " • ")
        }
        val source = if (executedAnyDeviceAction) ProcessingSource.DEVICE_ACTION else ProcessingSource.CLOUD_GEMINI
        val detail = if (decision.steps.isEmpty()) {
            "محادثة ذكية"
        } else {
            decision.steps.joinToString("+") { it.action.name }
        }

        container.repository.addMessage(MessageSender.SANAN, finalReply, source)
        container.repository.logAudit("Gemini ذكي", detail, isCloudCall = true)
        speakIfEnabled(finalReply)
    }

    private suspend fun executeSingleStep(
        step: AiAgentStep,
        dm: DeviceControlManager
    ): String? {
        return when (step.action) {
            AiAgentAction.CHAT -> null
            AiAgentAction.FLASHLIGHT_ON -> dm.setFlashlight(true).exceptionOrNull()?.message
            AiAgentAction.FLASHLIGHT_OFF -> dm.setFlashlight(false).exceptionOrNull()?.message
            AiAgentAction.VOLUME_UP -> { dm.adjustVolume(AudioManager.ADJUST_RAISE); null }
            AiAgentAction.VOLUME_DOWN -> { dm.adjustVolume(AudioManager.ADJUST_LOWER); null }
            AiAgentAction.VOLUME_MUTE -> { dm.adjustVolume(AudioManager.ADJUST_MUTE); null }
            AiAgentAction.SET_VOLUME_PERCENT -> {
                if (step.numberValue in 0..100) dm.setVolumePercent(step.numberValue)
                null
            }
            AiAgentAction.SET_BRIGHTNESS -> {
                val pct = if (step.numberValue in 1..100) step.numberValue else 40
                dm.setBrightnessPercent(pct).exceptionOrNull()?.message
            }
            AiAgentAction.SET_RINGER_NORMAL -> dm.setRingerMode(AudioManager.RINGER_MODE_NORMAL).exceptionOrNull()?.message
            AiAgentAction.SET_RINGER_VIBRATE -> dm.setRingerMode(AudioManager.RINGER_MODE_VIBRATE).exceptionOrNull()?.message
            AiAgentAction.SET_RINGER_SILENT -> dm.setRingerMode(AudioManager.RINGER_MODE_SILENT).exceptionOrNull()?.message
            AiAgentAction.LAUNCH_APP -> dm.launchAppByKeyword(step.targetText).exceptionOrNull()?.message
            AiAgentAction.OPEN_CAMERA -> dm.openCamera().exceptionOrNull()?.message
            AiAgentAction.OPEN_SETTINGS -> { dm.openSettingsScreen(Settings.ACTION_SETTINGS); null }
            AiAgentAction.OPEN_WIFI_PANEL -> { dm.openWifiPanel(); null }
            AiAgentAction.OPEN_BLUETOOTH -> { dm.openBluetoothSettings(); null }
            AiAgentAction.SET_ALARM -> {
                val hour = if (step.numberValue in 0..23) step.numberValue else 7
                val min = step.minuteValue.coerceIn(0, 59)
                if (!dm.setAlarm(hour, min)) "ما قدرت أفتح تطبيق المنبه على جهازك." else null
            }
            AiAgentAction.SET_TIMER -> {
                val seconds = if (step.numberValue >= 10) step.numberValue else 60
                if (!dm.setTimer(seconds)) "ما قدرت أفتح المؤقت على جهازك." else null
            }
            AiAgentAction.WEB_SEARCH -> {
                if (step.targetText.isNotBlank()) dm.webSearch(step.targetText)
                null
            }
            AiAgentAction.BATTERY_STATUS -> {
                val b = dm.getBatteryInfo()
                "البطارية ${b.percent}%${if (b.isCharging) " (يشحن)" else ""}"
            }
            AiAgentAction.TIME_NOW -> {
                "الساعة الآن " + SimpleDateFormat("hh:mm a", Locale.forLanguageTag("ar-SY")).format(Date())
            }
            AiAgentAction.DATE_TODAY -> {
                "اليوم " + SimpleDateFormat("EEEE، d MMMM yyyy", Locale.forLanguageTag("ar-SY")).format(Date())
            }
            AiAgentAction.SAVE_NOTE -> {
                if (step.targetText.isNotBlank()) container.repository.addNote(step.targetText)
                null
            }
            AiAgentAction.SHOW_NOTES -> {
                val active = container.repository.notes.first().filterNot { it.isDone }
                if (active.isEmpty()) "ما عندك ملاحظات محفوظة."
                else "ملاحظاتك: " + active.take(4).joinToString("، ") { it.content }
            }
            AiAgentAction.READ_NOTIFICATIONS -> buildNotificationsSpeech()
            AiAgentAction.READ_SCREEN -> AccessibilityBridge.readVisibleScreenSummary()
                ?: "فعّلي خدمة إمكانية الوصول أولاً لأقدر اقرأ الشاشة."
            AiAgentAction.SCREEN_CLICK_TEXT -> {
                if (!AccessibilityBridge.isConnected.value) "فعّلي إذن إمكانية الوصول للنقر على الأزرار."
                else if (AccessibilityBridge.clickByText(step.targetText)) null
                else "ما لقيت زر «${step.targetText}» ظاهر عالشاشة."
            }
            AiAgentAction.SCREEN_SCROLL_DOWN -> if (!AccessibilityBridge.scroll(true)) "تحتاج تفعيل إمكانية الوصول للتمرير." else null
            AiAgentAction.SCREEN_SCROLL_UP -> if (!AccessibilityBridge.scroll(false)) "تحتاج تفعيل إمكانية الوصول للتمرير." else null
            AiAgentAction.SCREEN_BACK -> if (!AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) "فعّلي إمكانية الوصول للرجوع." else null
            AiAgentAction.SCREEN_HOME -> if (!AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)) "فعّلي إمكانية الوصول للرئيسية." else null
            AiAgentAction.SCREEN_RECENTS -> if (!AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)) "فعّلي إمكانية الوصول للتطبيقات المفتوحة." else null
            AiAgentAction.SCREEN_NOTIFICATIONS -> if (!AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) "فعّلي إمكانية الوصول لشريط الإشعارات." else null
            AiAgentAction.SCREEN_QUICK_SETTINGS -> if (!AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) "فعّلي إمكانية الوصول للإعدادات السريعة." else null
            AiAgentAction.LOCK_SCREEN -> if (!AccessibilityBridge.lockScreen()) "فعّلي إمكانية الوصول لقفل الشاشة." else null
            AiAgentAction.TAKE_SCREENSHOT -> if (!AccessibilityBridge.takeScreenshot()) "فعّلي إمكانية الوصول لأخذ لقطة شاشة." else null
            AiAgentAction.CALL_CONTACT -> triggerContactConfirmation(step.targetText, PendingActionType.CALL, "")
            AiAgentAction.SEND_SMS_CONTACT -> triggerContactConfirmation(step.targetText, PendingActionType.SMS, step.messageBody)
            AiAgentAction.SEND_WHATSAPP_CONTACT -> triggerContactConfirmation(step.targetText, PendingActionType.WHATSAPP, step.messageBody)
            AiAgentAction.DISABLE_MIC -> { setMicEnabled(false); null }
            AiAgentAction.ENABLE_OFFLINE_MODE -> { setOfflineOnlyMode(true); null }
        }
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
                _lastActionTimestamp.value = System.currentTimeMillis()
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
