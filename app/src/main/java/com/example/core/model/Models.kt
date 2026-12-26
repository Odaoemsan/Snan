package com.example.core.model

import androidx.annotation.Keep

enum class SananNavTab(val route: String, val labelAr: String) {
    VOICE("voice", "المساعدة"),
    CONTROLS("controls", "التحكم"),
    PRIVACY("privacy", "الخصوصية")
}

enum class AssistantPhase(val labelAr: String) {
    IDLE("جاهزة"),
    WAKE_STANDBY("بانتظار «يا سنان»"),
    LISTENING("عم أسمعك..."),
    THINKING("عم فكر..."),
    SPEAKING("عم أحكي..."),
    MIC_OFF("الميكروفون مطفأ"),
    ERROR("صار خطأ")
}

enum class MessageSender {
    USER,
    SANAN,
    SYSTEM
}

enum class ProcessingSource(val labelAr: String) {
    LOCAL_OFFLINE("محلي • بدون إنترنت"),
    CLOUD_GEMINI("سحابي • Gemini AI"),
    DEVICE_ACTION("إجراء على الجهاز"),
    ERROR("تنبيه")
}

data class ChatMessage(
    val id: Long = 0,
    val sender: MessageSender,
    val text: String,
    val source: ProcessingSource = ProcessingSource.LOCAL_OFFLINE,
    val timestamp: Long = System.currentTimeMillis()
)

data class NoteItem(
    val id: Long = 0,
    val content: String,
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class PrivacyAuditEntry(
    val id: Long = 0,
    val category: String,
    val detail: String,
    val isCloudCall: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

data class ContactMatch(
    val id: String,
    val displayName: String,
    val phoneNumber: String
)

enum class PendingActionType(val labelAr: String) {
    SMS("إرسال رسالة نصية"),
    WHATSAPP("إرسال رسالة واتساب"),
    CALL("إجراء مكالمة")
}

data class PendingConfirmation(
    val type: PendingActionType,
    val contactName: String,
    val phoneNumber: String,
    val messageBody: String = ""
)

data class NotificationSummary(
    val key: String,
    val appName: String,
    val packageName: String,
    val title: String,
    val text: String,
    val postedAt: Long
)

data class LaunchableApp(
    val label: String,
    val packageName: String
)

data class UserPreferences(
    val offlineOnlyMode: Boolean = false,
    val micEnabled: Boolean = true,
    val wakeWordEnabled: Boolean = false,
    val foregroundServiceEnabled: Boolean = false,
    val ttsEnabled: Boolean = true,
    val ttsPitch: Float = 1.08f,
    val ttsRate: Float = 0.98f,
    val selectedVoiceName: String = "",
    val confirmBeforeContactAction: Boolean = true
)

data class SystemStatus(
    val micPermissionGranted: Boolean = false,
    val contactsPermissionGranted: Boolean = false,
    val notificationsPermissionGranted: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val batteryOptIgnored: Boolean = false,
    val overlayGranted: Boolean = false,
    val writeSettingsGranted: Boolean = false,
    val dndPolicyGranted: Boolean = false,
    val isOnline: Boolean = false,
    val batteryPercent: Int = 0,
    val isCharging: Boolean = false,
    val volumePercent: Int = 0,
    val brightnessPercent: Int = 0,
    val ringerModeLabel: String = "عادي",
    val flashlightOn: Boolean = false,
    val hasFlashlight: Boolean = false,
    val foregroundServiceRunning: Boolean = false,
    val speechRecognitionAvailable: Boolean = true,
    val ttsReady: Boolean = false,
    val activeVoiceLabel: String = "جاري تجهيز الصوت العربي...",
    val activeArabicVoices: List<String> = emptyList()
)

enum class AiAgentAction {
    CHAT,
    FLASHLIGHT_ON,
    FLASHLIGHT_OFF,
    VOLUME_UP,
    VOLUME_DOWN,
    VOLUME_MUTE,
    SET_VOLUME_PERCENT,
    SET_BRIGHTNESS,
    SET_RINGER_NORMAL,
    SET_RINGER_VIBRATE,
    SET_RINGER_SILENT,
    LAUNCH_APP,
    OPEN_CAMERA,
    OPEN_SETTINGS,
    OPEN_WIFI_PANEL,
    OPEN_BLUETOOTH,
    SET_ALARM,
    SET_TIMER,
    WEB_SEARCH,
    BATTERY_STATUS,
    TIME_NOW,
    DATE_TODAY,
    SAVE_NOTE,
    SHOW_NOTES,
    READ_NOTIFICATIONS,
    READ_SCREEN,
    SCREEN_CLICK_TEXT,
    SCREEN_SCROLL_DOWN,
    SCREEN_SCROLL_UP,
    SCREEN_BACK,
    SCREEN_HOME,
    SCREEN_RECENTS,
    SCREEN_NOTIFICATIONS,
    SCREEN_QUICK_SETTINGS,
    LOCK_SCREEN,
    TAKE_SCREENSHOT,
    CALL_CONTACT,
    SEND_SMS_CONTACT,
    SEND_WHATSAPP_CONTACT,
    DISABLE_MIC,
    ENABLE_OFFLINE_MODE
}

data class AiAgentStep(
    val action: AiAgentAction,
    val targetText: String = "",
    val messageBody: String = "",
    val numberValue: Int = -1,
    val minuteValue: Int = 0
)

data class AiAgentDecision(
    val replyAr: String,
    val steps: List<AiAgentStep>
)

sealed interface GeminiConnectionState {
    data object Idle : GeminiConnectionState
    data object Checking : GeminiConnectionState
    data class Connected(val latencyMs: Long, val sampleReply: String) : GeminiConnectionState
    data class OfflineBlocked(val reason: String) : GeminiConnectionState
    data class Error(val message: String) : GeminiConnectionState
}

@Keep
data class CapabilityItem(
    val titleAr: String,
    val status: CapabilityStatus,
    val descriptionAr: String
)

enum class CapabilityStatus(val labelAr: String) {
    NATIVE_FULL("مدعوم بالكامل"),
    PERMISSION_GATED("يتطلب إذن المستخدم"),
    PLATFORM_LIMITED("مقيد من نظام أندرويد")
}

val SANAN_CAPABILITIES_MATRIX: List<CapabilityItem> = listOf(
    CapabilityItem(
        titleAr = "التحكم بالأوامر المحلية دون إنترنت",
        status = CapabilityStatus.NATIVE_FULL,
        descriptionAr = "الوقت، التاريخ، البطارية، الصوت، الفلاش، الملاحظات والتذكيرات المحلية، وفتح التطبيقات تعمل محلياً 100%."
    ),
    CapabilityItem(
        titleAr = "المحادثة الذكية باللهجة السورية",
        status = CapabilityStatus.NATIVE_FULL,
        descriptionAr = "تعتمد على Gemini API بمفتاحك الخاص (GEMINI_API_KEY) مع تحويل تلقائي لمحرك احتياطي أسرع، وتتوقف فوراً عند تفعيل وضع عدم الاتصال."
    ),
    CapabilityItem(
        titleAr = "قراءة الإشعارات والتفاعل مع الشاشة",
        status = CapabilityStatus.PERMISSION_GATED,
        descriptionAr = "تستخدم خدمات أندرويد الرسمية NotificationListenerService و AccessibilityService وتبقى معطلة حتى يفعّلها المستخدم يدوياً من الإعدادات."
    ),
    CapabilityItem(
        titleAr = "البحث عن جهات الاتصال والرسائل والمكالمات",
        status = CapabilityStatus.PERMISSION_GATED,
        descriptionAr = "تتطلب إذن جهات الاتصال، ولا تنفّذ أي مكالمة أو رسالة بصمت؛ تفتح شاشة تأكيد واضحة ثم تطبيق الهاتف أو الرسائل الرسمي."
    ),
    CapabilityItem(
        titleAr = "الاستماع المستمر لكلمة النداء «يا سنان»",
        status = CapabilityStatus.PLATFORM_LIMITED,
        descriptionAr = "أندرويد لا يسمح لتطبيقات الطرف الثالث باستخدام شريحة DSP للاستماع أثناء إطفاء الشاشة كمساعد النظام. تعمل الخدمة محلياً عبر Foreground Service مع إشعار ظاهر ومؤشر ميكروفون حي."
    ),
    CapabilityItem(
        titleAr = "الصوت النسائي بلهجة سورية",
        status = CapabilityStatus.PLATFORM_LIMITED,
        descriptionAr = "النص والمفردات سورية ودودة، أما نبرة الصوت فـتعتمد على أصوات Android TTS المثبتة على الجهاز (مع ضبط الطبقة والسرعة لاختيار أقرب صوت عربي أنثوي)."
    ),
    CapabilityItem(
        titleAr = "تشغيل أو إطفاء الواي فاي والبيانات بصمت",
        status = CapabilityStatus.PLATFORM_LIMITED,
        descriptionAr = "منذ أندرويد 10 يمنع النظام تبديل Wi-Fi/البيانات مباشرة من الخلفية، لذلك تفتح سنان لوحة الإعدادات السريعة الرسمية للمستخدم بضغطة واحدة."
    ),
    CapabilityItem(
        titleAr = "إرسال الرسائل أو الاتصال التلقائي دون تأكيد",
        status = CapabilityStatus.PLATFORM_LIMITED,
        descriptionAr = "سياسات الأمان وGoogle Play تقيّد أذونات SEND_SMS وCALL_PHONE. تعتمد سنان مسار Intent آمن يعرض مسودة الرسالة لتأكيد المستخدم قبل الإرسال."
    )
)
