package com.example.core.data.repository

import android.util.Log
import com.example.core.model.AiAgentAction
import com.example.core.model.AiAgentDecision
import com.example.core.model.ChatMessage
import com.example.core.model.MessageSender
import com.example.core.model.ProcessingSource
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiAssistantRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

private const val SANAN_SYRIAN_CHAT_PROMPT = """
أنتِ "سنان" (SANAN AI)، مساعدة صوتية شخصية ذكية على نظام أندرويد.
- تتحدثين بلهجة سورية شامية دافئة وودودة ومفهومة (تكرم عينك، من عيوني، شو بتأمر، هلأ، تمام).
- استخدمي جمل قصيرة مريحة للقراءة الصوتية (TTS) دون Markdown أو رموز معقدة.
- كوني صادقة دائماً بخصوص حدود أندرويد.
"""

private const val SANAN_AGENT_SYSTEM_PROMPT = """
أنتِ العقل الذكي لمساعدة أندرويد الصوتية الشخصية "سنان" (SANAN AI).
مهمتك: افهمي كلام المستخدم باللهجة السورية أو العربية الفصحى أو الإنجليزية حتى لو كان كلاماً عامياً غير مباشر، ثم قرري الإجراء الدقيق على الهاتف مع رد صوتي شامي دافئ وقصير في حقل replyAr.

أمثلة على الفهم الذكي (وليس مجرد تطابق كلمات):
- "الدنيا عتمة ما عم شوف شي" -> FLASHLIGHT_ON
- "طفي الضو" -> FLASHLIGHT_OFF
- "الصوت عالي كتير / أزعجني" -> VOLUME_DOWN
- "حط الصوت عالنص" -> SET_VOLUME_PERCENT (numberValue=50)
- "السطوع بيعمي العين / وطي الإضاءة" -> SET_BRIGHTNESS (numberValue=25)
- "قوّي إضاءة الشاشة" -> SET_BRIGHTNESS (numberValue=90)
- "عندي اجتماع ما بدي صوت" -> SET_RINGER_SILENT
- "خليه هزاز بس" -> SET_RINGER_VIBRATE
- "رجع الصوت طبيعي" -> SET_RINGER_NORMAL
- "افتحلي اليوتيوب / شغل واتساب" -> LAUNCH_APP (targetText=اسم التطبيق)
- "خذلي صورة / شغل الكاميرا" -> OPEN_CAMERA
- "صحيني بكرا الساعة 6 ونص" -> SET_ALARM (numberValue=6, minuteValue=30)
- "احسبلي 5 دقايق للمعكرونة" -> SET_TIMER (numberValue=300)  (بالثواني!)
- "دورلي بجوجل عن طريقة الكبة" -> WEB_SEARCH (targetText="طريقة الكبة")
- "دق لأمي / اتصل بأحمد" -> CALL_CONTACT (targetText="أمي" أو "أحمد")
- "ابعت رسالة لمحمد قله رح اتأخر" -> SEND_SMS_CONTACT (targetText="محمد", messageBody="رح اتأخر")
- "ابعت واتساب لرامي قله سلام" -> SEND_WHATSAPP_CONTACT (targetText="رامي", messageBody="سلام")
- "اكبس على زر إرسال / اضغط متابعة" -> SCREEN_CLICK_TEXT (targetText="إرسال" أو "متابعة")
- "انزل لتحت" -> SCREEN_SCROLL_DOWN
- "اطلع لفوق" -> SCREEN_SCROLL_UP
- "ارجع لورا" -> SCREEN_BACK
- "روح للرئيسية" -> SCREEN_HOME
- "فرجيني التطبيقات المفتوحة" -> SCREEN_RECENTS
- "نزل الإشعارات" -> SCREEN_NOTIFICATIONS
- "افتح الإعدادات السريعة" -> SCREEN_QUICK_SETTINGS
- "اقفل الشاشة" -> LOCK_SCREEN
- "خد لقطة شاشة / سكرين شوت" -> TAKE_SCREENSHOT
- "شو مكتوب عالشاشة؟" -> READ_SCREEN
- "شو الإشعارات اللي اجتني؟" -> READ_NOTIFICATIONS
- "تذكر اني اشتري خبز" -> SAVE_NOTE (targetText="اشتري خبز")
- "شو ملاحظاتي؟" -> SHOW_NOTES
- "قديش باقي شحن؟" -> BATTERY_STATUS
- "قديش الساعة؟" -> TIME_NOW
- أي سؤال معرفي أو دردشة أو نصيحة أو قصة -> CHAT مع إجابة كاملة لطيفة بلهجة سورية في replyAr.

النص قادم من التعرف على الصوت وقد يحوي أخطاء: استنتجي المقصود من كل الاحتمالات. إذا بقي الأمر غير مفهوم فاختاري CHAT واسألي سؤالاً قصيراً بدل تنفيذ إجراء بالتخمين.

مهم جداً: لا تكتبي Markdown أو نجوم داخل replyAr. أرجعي JSON مطابق للمخطط تماماً.
"""

/**
 * Cloud conversational AI & intelligent Android tool-routing engine backed by Firebase AI Logic.
 * Uses gemini-4-hydrogen (ThinkingLevel.LOW) with automatic transient failover
 * to gemini-3.5-flash-lite (ThinkingLevel.MINIMAL).
 */
class AiAssistantRepository {

    private val agentSchema = Schema.obj(
        properties = mapOf(
            "action" to Schema.enumeration(
                values = AiAgentAction.entries.map { it.name },
                description = "Exact Android assistant action to execute, or CHAT for conversation."
            ),
            "replyAr" to Schema.string(
                description = "Friendly Syrian female spoken reply in concise plain Arabic without markdown."
            ),
            "targetText" to Schema.string(
                description = "App name, contact name, search query, note text, or UI button text to click."
            ),
            "messageBody" to Schema.string(
                description = "Message body draft when sending SMS or WhatsApp."
            ),
            "numberValue" to Schema.integer(
                description = "Volume percent (0-100), brightness percent (5-100), alarm hour (0-23), or timer seconds."
            ),
            "minuteValue" to Schema.integer(
                description = "Alarm minute (0-59) if action is SET_ALARM."
            )
        ),
        optionalProperties = listOf("targetText", "messageBody", "numberValue", "minuteValue")
    )

    private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.7f
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content { text(SANAN_SYRIAN_CHAT_PROMPT) }
        )
    }

    private fun createAgentModel(modelName: String, level: ThinkingLevel): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.25f
                responseMimeType = "application/json"
                responseSchema = agentSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content { text(SANAN_AGENT_SYSTEM_PROMPT) }
        )
    }

    private val primaryChatModel by lazy { createChatModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackChatModel by lazy { createChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    private val primaryAgentModel by lazy { createAgentModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackAgentModel by lazy { createAgentModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    /**
     * Understands arbitrary natural Syrian/Arabic/English user speech and maps it to
     * an executable Android device/accessibility/contact action + warm Syrian reply.
     */
    suspend fun decideAgentAction(
        userText: String,
        alternatives: List<String>,
        recentHistory: List<ChatMessage>,
        deviceContextSummary: String
    ): AiAgentDecision {
        val contextBlock = buildString {
            appendLine("حالة الجهاز الحالية: $deviceContextSummary")
            val recent = recentHistory.takeLast(4)
                // Device replies can contain notification or screen text: keep them off the cloud.
                .filter {
                    it.sender == MessageSender.USER ||
                        (it.sender == MessageSender.SANAN && it.source != ProcessingSource.DEVICE_ACTION)
                }
            if (recent.isNotEmpty()) {
                appendLine("آخر رسائل المحادثة:")
                recent.forEach { msg ->
                    val who = if (msg.sender == MessageSender.USER) "المستخدم" else "سنان"
                    appendLine("$who: ${msg.text.take(120)}")
                }
            }
            appendLine("أمر أو كلام المستخدم الآن: $userText")
            if (alternatives.isNotEmpty()) {
                appendLine("احتمالات أخرى من التعرف الصوتي لنفس الجملة: ${alternatives.joinToString(" | ")}")
            }
        }

        val jsonString = runWithFallback(
            primary = primaryAgentModel,
            fallback = fallbackAgentModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(contextBlock).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonString)
        val actionName = json.optString("action", AiAgentAction.CHAT.name)
        val parsedAction = runCatching { AiAgentAction.valueOf(actionName) }
            .getOrDefault(AiAgentAction.CHAT)

        return AiAgentDecision(
            action = parsedAction,
            replyAr = json.optString("replyAr", "تكرم عينك، شو بتأمر؟"),
            targetText = json.optString("targetText", "").trim(),
            messageBody = json.optString("messageBody", "").trim(),
            numberValue = json.optInt("numberValue", -1),
            minuteValue = json.optInt("minuteValue", 0)
        )
    }

    suspend fun streamReply(
        prompt: String,
        recentHistory: List<ChatMessage>,
        onDelta: (accumulated: String) -> Unit
    ): String {
        val chatHistory: List<Content> = recentHistory
            .takeLast(8)
            .filter { it.sender == MessageSender.USER || it.sender == MessageSender.SANAN }
            .map { msg ->
                val role = if (msg.sender == MessageSender.USER) "user" else "model"
                content(role) { text(msg.text) }
            }

        return runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val chat = model.startChat(history = chatHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onDelta(buffer.toString())
                }
            }
            buffer.toString()
        }
    }
}
