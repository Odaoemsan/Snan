package com.example.core.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.sananPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sanan_preferences"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val OFFLINE_ONLY = booleanPreferencesKey("offline_only_mode")
        val MIC_ENABLED = booleanPreferencesKey("mic_enabled")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val FGS_ENABLED = booleanPreferencesKey("fgs_enabled")
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val SELECTED_VOICE = stringPreferencesKey("selected_voice_name")
        val CONFIRM_CONTACT = booleanPreferencesKey("confirm_before_contact_action")
    }

    val preferences: Flow<UserPreferences> = context.sananPrefsDataStore.data.map { prefs ->
        UserPreferences(
            offlineOnlyMode = prefs[Keys.OFFLINE_ONLY] ?: false,
            micEnabled = prefs[Keys.MIC_ENABLED] ?: true,
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: false,
            foregroundServiceEnabled = prefs[Keys.FGS_ENABLED] ?: false,
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.08f,
            ttsRate = prefs[Keys.TTS_RATE] ?: 0.98f,
            selectedVoiceName = prefs[Keys.SELECTED_VOICE] ?: "",
            confirmBeforeContactAction = prefs[Keys.CONFIRM_CONTACT] ?: true
        )
    }

    suspend fun setOfflineOnly(enabled: Boolean) {
        context.sananPrefsDataStore.edit { it[Keys.OFFLINE_ONLY] = enabled }
    }

    suspend fun setMicEnabled(enabled: Boolean) {
        context.sananPrefsDataStore.edit { it[Keys.MIC_ENABLED] = enabled }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.sananPrefsDataStore.edit { it[Keys.WAKE_WORD_ENABLED] = enabled }
    }

    suspend fun setForegroundServiceEnabled(enabled: Boolean) {
        context.sananPrefsDataStore.edit { it[Keys.FGS_ENABLED] = enabled }
    }

    suspend fun setTtsEnabled(enabled: Boolean) {
        context.sananPrefsDataStore.edit { it[Keys.TTS_ENABLED] = enabled }
    }

    suspend fun setTtsPitch(pitch: Float) {
        context.sananPrefsDataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.75f, 1.4f) }
    }

    suspend fun setTtsRate(rate: Float) {
        context.sananPrefsDataStore.edit { it[Keys.TTS_RATE] = rate.coerceIn(0.75f, 1.35f) }
    }

    suspend fun setSelectedVoice(voiceName: String) {
        context.sananPrefsDataStore.edit { it[Keys.SELECTED_VOICE] = voiceName }
    }

    suspend fun setConfirmBeforeContact(enabled: Boolean) {
        context.sananPrefsDataStore.edit { it[Keys.CONFIRM_CONTACT] = enabled }
    }
}
