package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Modular interface for local wake-word detection so a dedicated native DSP/TFLite/Vosk
 * model can be plugged in later without touching the UI or ViewModel.
 */
interface WakeWordDetector {
    fun containsWakeWord(transcript: String): Boolean
    fun stripWakeWord(transcript: String): String
}

/**
 * Keyword matcher for Arabic wake-word variants of "يا سنان".
 * Handles natural Levantine/Syrian pronunciation & common ASR spellings.
 */
class LocalWakeWordEngine : WakeWordDetector {

    private val wakePatterns = listOf(
        "يا سنان",
        "ياسنان",
        "يا سينان",
        "ياسينان",
        "يا صنان",
        "يا سنن",
        "مرحبا سنان",
        "أهلاً سنان",
        "سنان",
        "ya sanan",
        "sanan"
    )

    override fun containsWakeWord(transcript: String): Boolean {
        val normalized = normalizeArabic(transcript)
        return wakePatterns.any { pattern ->
            val word = Regex.escape(normalizeArabic(pattern))
            Regex("(^|[\\s،,.!؟?])$word($|[\\s،,.!؟?])").containsMatchIn(normalized)
        }
    }

    override fun stripWakeWord(transcript: String): String {
        var result = transcript.trim()
        for (pattern in wakePatterns) {
            val regex = Regex("^\\s*${Regex.escape(pattern)}[\\s،,.!؟]*", RegexOption.IGNORE_CASE)
            result = result.replace(regex, "")
        }
        return result.trim()
    }

    private fun normalizeArabic(text: String): String {
        return text
            .lowercase()
            .replace(Regex("[ًٌٍَُِّْ]"), "") // Strip diacritics
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ى', 'ي')
            .replace('ة', 'ه')
            .trim()
    }
}

/**
 * Native Android Arabic SpeechRecognizer wrapper with real-time RMS audio level reporting.
 */
class ArabicSpeechRecognizerManager(
    context: Context,
    private val onResult: (List<String>) -> Unit,
    private val onError: (Int, String) -> Unit
) {
    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null

    /** True from startListening until a result, an error or a stop. */
    var isBusy = false
        private set

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    val isAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun startListening(preferOffline: Boolean) {
        if (!isAvailable) {
            onError(SpeechRecognizer.ERROR_CLIENT, "خدمة التعرف على الصوت غير متوفرة على هذا الجهاز حالياً.")
            return
        }
        stopListening()

        val sr = SpeechRecognizer.createSpeechRecognizer(appContext)
        recognizer = sr
        isBusy = true
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _isListening.value = true
                _partialText.value = ""
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _rmsLevel.value = normalized
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                _isListening.value = false
                _rmsLevel.value = 0f
            }

            override fun onError(error: Int) {
                isBusy = false
                _isListening.value = false
                _rmsLevel.value = 0f
                val message = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "مشكلة بالتقاط الصوت من الميكروفون."
                    SpeechRecognizer.ERROR_NO_MATCH -> "ما سمعت كلام واضح، جربي تحكي مرة تانية."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "انتهى وقت الاستماع دون صوت."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "لازم نسمح بإذن الميكروفون أولاً."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "التعرف السحابي يحتاج إنترنت؛ فيكي تحمّلي حزمة العربية دون اتصال من إعدادات الجهاز."
                    else -> "تعذر التعرف على الكلام (رمز $error)."
                }
                onError(error, message)
            }

            override fun onResults(results: Bundle?) {
                isBusy = false
                _isListening.value = false
                _rmsLevel.value = 0f
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val alternatives = matches.orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct()
                _partialText.value = ""
                if (alternatives.isNotEmpty()) {
                    onResult(alternatives)
                } else {
                    onError(SpeechRecognizer.ERROR_NO_MATCH, "ما وصلني نص واضح، ممكن تعيدي؟")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                _partialText.value = matches?.firstOrNull().orEmpty()
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SY")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SY")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        runCatching { sr.startListening(intent) }.onFailure {
            isBusy = false
            _isListening.value = false
            onError(SpeechRecognizer.ERROR_CLIENT, "ما قدرنا نبدأ الميكروفون على هذا الجهاز.")
        }
    }

    fun stopListening() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.destroy()
        }
        recognizer = null
        isBusy = false
        _isListening.value = false
        _rmsLevel.value = 0f
    }

    fun release() {
        stopListening()
    }
}
