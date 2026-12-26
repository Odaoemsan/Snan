package com.example.core.data.repository

import android.util.Log
import com.example.BuildConfig
import com.example.core.model.AiAgentAction
import com.example.core.model.AiAgentDecision
import com.example.core.model.AiAgentStep
import com.example.core.model.ChatMessage
import com.example.core.model.MessageSender
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

private const val TAG = "AiAssistantRepo"
private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val PLACEHOLDER_KEY = "MY_GEMINI_API_KEY"

private const val SANAN_AGENT_SYSTEM_PROMPT = """
أنتِ "سنان" (SANAN AI)، العقل الذكي لمساعدة أندرويد الصوتية الشخصية.
مهمتك المزدوجة:
1. افهمي كلام المستخدم باللهجة السورية أو العربية الفصحى أو الإنجليزية مهما كان عامياً أو غير مباشر أو مركّباً من عدة طلبات معاً، وتجاوبي معه بلطافة ودفء وذكاء بلهجة سورية شامية طبيعية وقصيرة ومناسبة للنطق الصوتي (بدون Markdown أو نجوم).
2. أرجعي قائمة الإجراءات (`actions`) التي يجب تنفيذها على الهاتف بالترتيب. إذا كان الكلام دردشة أو سؤالاً عاماً فقط بدون طلب تنفيذ شيء على الهاتف، أرجعي مصفوفة `actions` فارغة `[]` وأجيبي بالكامل في `replyAr`.
3. إذا طلب المستخدم أكثر من أمر بجملة واحدة (مثلاً: "شغلي الفلاش وارفع الصوت وحط منبه الساعة 7")، ضعي كل أمر كعنصر مستقل داخل `actions` ليُنفَّذ كلها!

الأوامر المتاحة داخل `action`:
- FLASHLIGHT_ON / FLASHLIGHT_OFF
- VOLUME_UP / VOLUME_DOWN / VOLUME_MUTE / SET_VOLUME_PERCENT (numberValue: 0..100)
- SET_BRIGHTNESS (numberValue: 5..100)
- SET_RINGER_NORMAL / SET_RINGER_VIBRATE / SET_RINGER_SILENT
- LAUNCH_APP (targetText: اسم التطبيق مثل youtube أو whatsapp أو telegram أو chrome أو maps أو اسم أي تطبيق)
- OPEN_CAMERA / OPEN_SETTINGS / OPEN_WIFI_PANEL / OPEN_BLUETOOTH
- SET_ALARM (numberValue: ساعة 0..23، minuteValue: دقيقة 0..59)
- SET_TIMER (numberValue: المدة بالثواني!)
- WEB_SEARCH (targetText: عبارة البحث)
- BATTERY_STATUS / TIME_NOW / DATE_TODAY
- SAVE_NOTE (targetText: نص الملاحظة) / SHOW_NOTES
- READ_NOTIFICATIONS / READ_SCREEN
- SCREEN_CLICK_TEXT (targetText: نص الزر الظاهر على الشاشة)
- SCREEN_SCROLL_DOWN / SCREEN_SCROLL_UP / SCREEN_BACK / SCREEN_HOME / SCREEN_RECENTS / SCREEN_NOTIFICATIONS / SCREEN_QUICK_SETTINGS
- LOCK_SCREEN / TAKE_SCREENSHOT
- CALL_CONTACT (targetText: اسم الشخص)
- SEND_SMS_CONTACT (targetText: اسم الشخص، messageBody: نص الرسالة)
- SEND_WHATSAPP_CONTACT (targetText: اسم الشخص، messageBody: نص الرسالة)
- DISABLE_MIC / ENABLE_OFFLINE_MODE

كوني صادقة تماماً: لا تدّعي أنكِ فتحتِ إعداداً محمياً كالواي فاي بصمت أو أرسلتِ رسالة دون تأكيد المستخدم.
إذا كان هناك نص شاشة حالي مرفق في السياق، استخدميه لفهم سؤال المستخدم والإجابة بدقة أو اختيار الزر الصحيح للنقر.
"""

private class GeminiHttpException(
    val statusCode: Int,
    override val message: String
) : IOException(message)

/**
 * Direct Gemini REST API repository using BuildConfig.GEMINI_API_KEY
 * (injected via AI Studio Secrets / GitHub Actions .env) with x-goog-api-key header.
 * Uses gemini-4-hydrogen (thinkingLevel: low) with transient failover
 * to gemini-3.5-flash-lite (thinkingLevel: minimal).
 */
class AiAssistantRepository {

    private val apiKey: String
        get() = BuildConfig.GEMINI_API_KEY.trim()

    val isConfigured: Boolean
        get() = apiKey.isNotBlank() && apiKey != PLACEHOLDER_KEY

    private fun ensureConfigured(): String {
        val key = apiKey
        if (key.isBlank() || key == PLACEHOLDER_KEY) {
            throw IllegalStateException(
                "مفتاح GEMINI_API_KEY غير مضاف في هذه النسخة. أضفه في Secrets في AI Studio أو GitHub Actions Secrets ثم أعد البناء."
            )
        }
        return key
    }

    private fun buildMultiActionResponseSchema(): JSONObject {
        val actionValues = JSONArray().apply {
            AiAgentAction.entries
                .filterNot { it == AiAgentAction.CHAT }
                .forEach { put(it.name) }
        }

        val stepProperties = JSONObject().apply {
            put(
                "action",
                JSONObject()
                    .put("type", "STRING")
                    .put("enum", actionValues)
                    .put("description", "Single native Android action to execute.")
            )
            put(
                "targetText",
                JSONObject()
                    .put("type", "STRING")
                    .put("description", "App name, contact name, search query, note text, or UI button label.")
            )
            put(
                "messageBody",
                JSONObject()
                    .put("type", "STRING")
                    .put("description", "Message body draft when sending SMS or WhatsApp.")
            )
            put(
                "numberValue",
                JSONObject()
                    .put("type", "INTEGER")
                    .put("description", "Volume % (0-100), brightness % (5-100), alarm hour (0-23), or timer seconds.")
            )
            put(
                "minuteValue",
                JSONObject()
                    .put("type", "INTEGER")
                    .put("description", "Alarm minute (0-59) when action is SET_ALARM.")
            )
        }

        val stepSchema = JSONObject().apply {
            put("type", "OBJECT")
            put("properties", stepProperties)
            put("required", JSONArray().put("action"))
        }

        val rootProperties = JSONObject().apply {
            put(
                "replyAr",
                JSONObject()
                    .put("type", "STRING")
                    .put("description", "Warm Syrian Arabic spoken reply covering all requested actions or answering the question directly without markdown.")
            )
            put(
                "actions",
                JSONObject()
                    .put("type", "ARRAY")
                    .put("items", stepSchema)
                    .put("description", "Ordered list of device actions to execute. Leave empty [] for pure conversation.")
            )
        }

        return JSONObject().apply {
            put("type", "OBJECT")
            put("properties", rootProperties)
            put("required", JSONArray().put("replyAr").put("actions"))
        }
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is SocketTimeoutException) return true
        if (e is GeminiHttpException) {
            return e.statusCode in setOf(429, 503, 504)
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primaryModel: String,
        primaryThinkingLevel: String,
        fallbackModel: String,
        fallbackThinkingLevel: String,
        block: suspend (modelName: String, thinkingLevel: String, timeoutMs: Long) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) {
                block(primaryModel, primaryThinkingLevel, PRIMARY_TIMEOUT_MS)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model $primaryModel timed out; falling back to $fallbackModel", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model $primaryModel hit transient error; falling back to $fallbackModel", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) {
            block(fallbackModel, fallbackThinkingLevel, FALLBACK_TIMEOUT_MS)
        }
    }

    private suspend fun postGenerateContent(
        key: String,
        modelName: String,
        body: JSONObject,
        readTimeoutMs: Int
    ): String = withContext(Dispatchers.IO) {
        val endpoint = URL("$BASE_URL/$modelName:generateContent")
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = readTimeoutMs
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", key)
        }

        try {
            connection.outputStream.use { out ->
                out.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val rawResponse = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                val apiErrorMessage = parseApiErrorMessage(rawResponse)
                val friendly = when (code) {
                    400 -> "طلب غير صالح (HTTP 400): $apiErrorMessage"
                    401 -> "مفتاح Gemini API غير صالح أو مفقود (HTTP 401): $apiErrorMessage"
                    403 -> "مفتاح Gemini API مرفوض أو غير مفعّل لهذا الطلب (HTTP 403): $apiErrorMessage"
                    429 -> "تم تجاوز حد الطلبات مؤقتاً (HTTP 429): $apiErrorMessage"
                    else -> "خطأ من خادم Gemini (HTTP $code): $apiErrorMessage"
                }
                throw GeminiHttpException(code, friendly)
            }

            extractTextFromResponse(rawResponse)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseApiErrorMessage(rawBody: String): String {
        return runCatching {
            JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { rawBody.take(180).ifBlank { "استجابة فارغة" } }
    }

    private fun extractTextFromResponse(rawJson: String): String {
        val root = JSONObject(rawJson)
        val candidates = root.optJSONArray("candidates") ?: return ""
        if (candidates.length() == 0) {
            val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            if (blockReason.isNotBlank()) {
                throw IllegalStateException("تم حجب الرد بسبب: $blockReason")
            }
            return ""
        }
        val parts = candidates.getJSONObject(0)
            .optJSONObject("content")
            ?.optJSONArray("parts") ?: return ""

        val buffer = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            // Skip internal thinking parts when present
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) buffer.append(text)
        }
        return buffer.toString().trim()
    }

    private fun buildRequestBody(
        userPrompt: String,
        thinkingLevel: String,
        temperature: Double,
        maxOutputTokens: Int,
        systemPrompt: String? = null,
        responseSchema: JSONObject? = null
    ): JSONObject {
        val genConfig = JSONObject().apply {
            put("temperature", temperature)
            put("maxOutputTokens", maxOutputTokens)
            put("thinkingConfig", JSONObject().put("thinkingLevel", thinkingLevel))
            if (responseSchema != null) {
                put("responseMimeType", "application/json")
                put("responseSchema", responseSchema)
            }
        }

        return JSONObject().apply {
            if (!systemPrompt.isNullOrBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemPrompt))
                    )
                )
            }
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                )
            )
            put("generationConfig", genConfig)
        }
    }

    /**
     * Real live connectivity check against Gemini REST API using BuildConfig.GEMINI_API_KEY.
     * Returns pair of (latencyMs, authentic reply text). Throws on real errors.
     */
    suspend fun testLiveConnection(): Pair<Long, String> {
        val key = ensureConfigured()
        val start = System.currentTimeMillis()
        val reply = runWithFallback(
            primaryModel = FALLBACK_MODEL,
            primaryThinkingLevel = "minimal",
            fallbackModel = PRIMARY_MODEL,
            fallbackThinkingLevel = "low"
        ) { modelName, level, timeoutMs ->
            val payload = buildRequestBody(
                userPrompt = "ردي بجملة سورية قصيرة جداً ومبتسمة تؤكدين فيها إنك سنان ومتصلة وجاهزة.",
                thinkingLevel = level,
                temperature = 0.4,
                maxOutputTokens = 128
            )
            postGenerateContent(key, modelName, payload, readTimeoutMs = timeoutMs.toInt())
        }
        val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        if (reply.isBlank()) {
            throw IllegalStateException("وصل رد فارغ من Gemini.")
        }
        return latency to reply
    }

    /**
     * Understands single or compound natural Syrian/Arabic/English user commands,
     * optionally using visible screen text context when Accessibility is enabled.
     */
    suspend fun decideMultiAction(
        userText: String,
        recentHistory: List<ChatMessage>,
        deviceContextSummary: String,
        screenContext: String? = null
    ): AiAgentDecision {
        val key = ensureConfigured()
        val contextBlock = buildString {
            appendLine("حالة الجهاز الحالية: $deviceContextSummary")
            if (!screenContext.isNullOrBlank()) {
                appendLine("النص الظاهر على الشاشة الآن: ${screenContext.take(450)}")
            }
            val recent = recentHistory.takeLast(6)
                .filter { it.sender == MessageSender.USER || it.sender == MessageSender.SANAN }
            if (recent.isNotEmpty()) {
                appendLine("سياق المحادثة الأخيرة:")
                recent.forEach { msg ->
                    val who = if (msg.sender == MessageSender.USER) "المستخدم" else "سنان"
                    appendLine("$who: ${msg.text.take(150)}")
                }
            }
            appendLine("كلام أو أمر المستخدم الآن: $userText")
        }

        val schema = buildMultiActionResponseSchema()
        val jsonString = runWithFallback(
            primaryModel = PRIMARY_MODEL,
            primaryThinkingLevel = "low",
            fallbackModel = FALLBACK_MODEL,
            fallbackThinkingLevel = "minimal"
        ) { modelName, level, timeoutMs ->
            val payload = buildRequestBody(
                userPrompt = contextBlock,
                thinkingLevel = level,
                temperature = 0.3,
                maxOutputTokens = 4096,
                systemPrompt = SANAN_AGENT_SYSTEM_PROMPT,
                responseSchema = schema
            )
            postGenerateContent(key, modelName, payload, readTimeoutMs = timeoutMs.toInt())
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("لم يرجع Gemini أي بيانات.")
        }

        val json = JSONObject(jsonString)
        val replyAr = json.optString("replyAr", "تكرم عينك، شو بتأمر؟")
        val actionsArray = json.optJSONArray("actions")
        val steps = mutableListOf<AiAgentStep>()
        if (actionsArray != null) {
            for (i in 0 until actionsArray.length()) {
                val obj = actionsArray.optJSONObject(i) ?: continue
                val actionName = obj.optString("action", "")
                val parsedAction = runCatching { AiAgentAction.valueOf(actionName) }.getOrNull() ?: continue
                if (parsedAction == AiAgentAction.CHAT) continue
                steps.add(
                    AiAgentStep(
                        action = parsedAction,
                        targetText = obj.optString("targetText", "").trim(),
                        messageBody = obj.optString("messageBody", "").trim(),
                        numberValue = obj.optInt("numberValue", -1),
                        minuteValue = obj.optInt("minuteValue", 0)
                    )
                )
            }
        }
        return AiAgentDecision(replyAr = replyAr, steps = steps)
    }
}
