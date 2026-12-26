package com.example.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "SananTtsEngine"

/**
 * Local offline-capable Arabic Text-To-Speech engine.
 * Prioritizes Arabic female voices (Syrian/Levantine preferred if installed on the device)
 * and tunes pitch/rate for a warm conversational Syrian persona.
 */
class SananTtsEngine(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _activeVoiceLabel = MutableStateFlow("جاري تجهيز الصوت العربي...")
    val activeVoiceLabel: StateFlow<String> = _activeVoiceLabel.asStateFlow()

    private val _availableArabicVoices = MutableStateFlow<List<String>>(emptyList())
    val availableArabicVoices: StateFlow<List<String>> = _availableArabicVoices.asStateFlow()

    private var pitch: Float = 1.08f
    private var rate: Float = 0.98f
    @Volatile
    private var onSpeechFinished: (() -> Unit)? = null

    fun setOnSpeechFinishedListener(listener: (() -> Unit)?) {
        onSpeechFinished = listener
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            _isReady.value = false
            _activeVoiceLabel.value = "محرك النطق غير متوفر على هذا الجهاز"
            Log.e(TAG, "TTS init failed with status=$status")
            return
        }

        val engine = tts ?: return
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isSpeaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                _isSpeaking.value = false
                onSpeechFinished?.invoke()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _isSpeaking.value = false
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                _isSpeaking.value = false
                Log.w(TAG, "TTS utterance error code=$errorCode")
            }
        })

        val arabicVoices = runCatching {
            engine.voices
                ?.filter { it.locale.language.equals("ar", ignoreCase = true) }
                ?.sortedByDescending { scoreFemaleSyrianPreference(it.name, it.locale.country) }
                ?: emptyList()
        }.getOrDefault(emptyList())

        _availableArabicVoices.value = arabicVoices.map { it.name }

        if (arabicVoices.isNotEmpty()) {
            val best = arabicVoices.first()
            engine.voice = best
            _activeVoiceLabel.value = formatVoiceLabel(best.name, best.locale.country)
        } else {
            val syLocale = Locale.forLanguageTag("ar-SY")
            val result = engine.setLanguage(syLocale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.forLanguageTag("ar"))
                _activeVoiceLabel.value = "صوت عربي افتراضي (قد تحتاج تحميل حزمة الصوت من إعدادات الجهاز)"
            } else {
                _activeVoiceLabel.value = "العربية - سوريا (صوت النظام الافتراضي)"
            }
        }

        engine.setPitch(pitch)
        engine.setSpeechRate(rate)
        _isReady.value = true
    }

    fun applySettings(pitch: Float, rate: Float, preferredVoiceName: String) {
        this.pitch = pitch.coerceIn(0.75f, 1.4f)
        this.rate = rate.coerceIn(0.75f, 1.35f)
        val engine = tts ?: return
        engine.setPitch(this.pitch)
        engine.setSpeechRate(this.rate)

        if (preferredVoiceName.isNotBlank() && _isReady.value) {
            val target = runCatching {
                engine.voices?.firstOrNull { it.name == preferredVoiceName }
            }.getOrNull()
            if (target != null) {
                engine.voice = target
                _activeVoiceLabel.value = formatVoiceLabel(target.name, target.locale.country)
            }
        }
    }

    fun speak(text: String) {
        if (!_isReady.value || text.isBlank()) return
        val cleaned = sanitizeForSpeech(text)
        if (cleaned.isBlank()) return
        val queued = tts?.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        // Mark as speaking right away so the background loop does not record our own voice.
        if (queued == TextToSpeech.SUCCESS) _isSpeaking.value = true
    }

    fun stop() {
        tts?.stop()
        _isSpeaking.value = false
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
    }

    private fun scoreFemaleSyrianPreference(name: String, country: String): Int {
        val lower = name.lowercase()
        var score = 0
        if (country.equals("SY", true)) score += 60
        else if (country.equals("LB", true) || country.equals("JO", true)) score += 40
        else if (country.equals("EG", true)) score += 20
        // Common Google/Samsung Arabic female voice markers
        if (listOf("female", "woman", "sfa", "ar-xa-x-arc", "ar-xa-x-ard", "ar-xa-x-are", "hoda", "laila", "salma", "mariam", "fatima").any { it in lower }) {
            score += 35
        }
        if ("network" !in lower) score += 10 // Prefer offline-capable local voice
        return score
    }

    private fun formatVoiceLabel(name: String, country: String): String {
        val region = when (country.uppercase()) {
            "SY" -> "سوريا"
            "LB" -> "لبنان"
            "JO" -> "الأردن"
            "EG" -> "مصر"
            "SA" -> "السعودية"
            else -> "عربي"
        }
        val shortName = name.substringAfterLast("-").take(14)
        return "صوت $region ($shortName)"
    }

    private fun sanitizeForSpeech(raw: String): String {
        return raw
            .replace(Regex("[*_`#~>•]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
