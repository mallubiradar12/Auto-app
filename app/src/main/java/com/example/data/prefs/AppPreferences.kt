package com.example.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "saarthi_local_prefs")

data class LocalPrefsState(
    val themeId: String = "sunrise_light",
    val momoAccentTheme: String = "gold",
    val language: String = "en",
    val shakeEnabled: Boolean = false,
    val shakeStrength: String = "normal",
    val shakeVibrate: Boolean = true,
    val wakeWordEnabled: Boolean = false,
    val wakeWordPaused: Boolean = false,
    val wakeWordNoiseProfile: String = "normal",
    val autoReplyActive: Boolean = false,
    val autoReplyApp: String = "WhatsApp",
    val autoReplyTarget: String = "All messages",
    val autoReplyTone: String = "friendly",
    val autoReplyDuration: String = "1 hour",
    val voiceReadMessages: Boolean = false,
    val voiceReadHeadphonesOnly: Boolean = true,
    val dailyRecapEnabled: Boolean = true,
    val dailyRecapHour: Int = 21,
    val dailyRecapMinute: Int = 0,
    val lastMoodLabel: String = "Ready",
    val taskerBridgeEnabled: Boolean = false,
    val quietNightsEnabled: Boolean = true,
    val useCustomEndpoint: Boolean = false,
    val speechLanguage: String = "auto",
    val voiceEngine: String = "android",
    val floatingMomoEnabled: Boolean = true,
    val selectedVoiceName: String = "preset_momo_classic",
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val autoSpeakReplies: Boolean = true,
    val handsFreeVoiceLoop: Boolean = false,
    val floatingBubbleEdge: String = "right",
    val floatingBubbleYFraction: Float = 0.38f,
)

class AppPreferences(private val context: Context) {
    val stateFlow: Flow<LocalPrefsState> = context.dataStore.data.map { prefs ->
        LocalPrefsState(
            themeId = prefs[Keys.THEME_ID] ?: "sunrise_light",
            momoAccentTheme = prefs[Keys.MOMO_ACCENT_THEME] ?: "gold",
            language = prefs[Keys.LANGUAGE] ?: "en",
            shakeEnabled = prefs[Keys.SHAKE_ENABLED] ?: false,
            shakeStrength = prefs[Keys.SHAKE_STRENGTH] ?: "normal",
            shakeVibrate = prefs[Keys.SHAKE_VIBRATE] ?: true,
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: false,
            wakeWordPaused = prefs[Keys.WAKE_WORD_PAUSED] ?: false,
            wakeWordNoiseProfile = prefs[Keys.WAKE_NOISE] ?: "normal",
            autoReplyActive = prefs[Keys.AUTO_REPLY_ACTIVE] ?: false,
            autoReplyApp = prefs[Keys.AUTO_REPLY_APP] ?: "WhatsApp",
            autoReplyTarget = prefs[Keys.AUTO_REPLY_TARGET] ?: "All messages",
            autoReplyTone = prefs[Keys.AUTO_REPLY_TONE] ?: "friendly",
            autoReplyDuration = prefs[Keys.AUTO_REPLY_DURATION] ?: "1 hour",
            voiceReadMessages = prefs[Keys.VOICE_READ_MESSAGES] ?: false,
            voiceReadHeadphonesOnly = prefs[Keys.VOICE_READ_HEADPHONES_ONLY] ?: true,
            dailyRecapEnabled = prefs[Keys.DAILY_RECAP_ENABLED] ?: true,
            dailyRecapHour = (prefs[Keys.DAILY_RECAP_HOUR]?.toIntOrNull() ?: 21).coerceIn(0, 23),
            dailyRecapMinute = (prefs[Keys.DAILY_RECAP_MINUTE]?.toIntOrNull() ?: 0).coerceIn(0, 59),
            lastMoodLabel = prefs[Keys.LAST_MOOD_LABEL] ?: "Ready",
            taskerBridgeEnabled = prefs[Keys.TASKER_ENABLED] ?: false,
            quietNightsEnabled = prefs[Keys.QUIET_NIGHTS] ?: true,
            useCustomEndpoint = prefs[Keys.CUSTOM_ENDPOINT] ?: false,
            speechLanguage = prefs[Keys.SPEECH_LANG] ?: "auto",
            voiceEngine = prefs[Keys.VOICE_ENGINE] ?: "android",
            floatingMomoEnabled = prefs[Keys.FLOATING_MOMO] ?: true,
            selectedVoiceName = prefs[Keys.SELECTED_VOICE_NAME] ?: "preset_momo_classic",
            ttsSpeechRate = prefs[Keys.TTS_SPEECH_RATE] ?: 1.0f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
            autoSpeakReplies = prefs[Keys.AUTO_SPEAK_REPLIES] ?: true,
            handsFreeVoiceLoop = prefs[Keys.HANDS_FREE_LOOP] ?: false,
            floatingBubbleEdge = prefs[Keys.FLOATING_BUBBLE_EDGE] ?: "right",
            floatingBubbleYFraction = (prefs[Keys.FLOATING_BUBBLE_Y] ?: 0.38f).coerceIn(0.12f, 0.82f),
        )
    }

    suspend fun setTheme(themeId: String) = context.dataStore.edit { it[Keys.THEME_ID] = themeId }
    suspend fun setMomoAccentTheme(accentId: String) = context.dataStore.edit {
        it[Keys.MOMO_ACCENT_THEME] = accentId.lowercase().takeIf { id -> id in setOf("gold", "ocean", "emerald", "rose") } ?: "gold"
    }
    suspend fun setLanguage(lang: String) = context.dataStore.edit { it[Keys.LANGUAGE] = lang }
    suspend fun setShake(enabled: Boolean, strength: String? = null, vibrate: Boolean? = null) =
        context.dataStore.edit {
            it[Keys.SHAKE_ENABLED] = enabled
            if (strength != null) it[Keys.SHAKE_STRENGTH] = strength
            if (vibrate != null) it[Keys.SHAKE_VIBRATE] = vibrate
        }
    suspend fun setWakeWord(enabled: Boolean, noiseProfile: String? = null, paused: Boolean? = null) =
        context.dataStore.edit {
            it[Keys.WAKE_WORD_ENABLED] = enabled
            if (noiseProfile != null) it[Keys.WAKE_NOISE] = noiseProfile
            if (paused != null) it[Keys.WAKE_WORD_PAUSED] = paused
        }
    suspend fun setWakeWordPaused(paused: Boolean) = context.dataStore.edit { it[Keys.WAKE_WORD_PAUSED] = paused }
    suspend fun setAutoReply(
        active: Boolean,
        app: String? = null,
        target: String? = null,
        tone: String? = null,
        duration: String? = null,
    ) = context.dataStore.edit {
        it[Keys.AUTO_REPLY_ACTIVE] = active
        if (app != null) it[Keys.AUTO_REPLY_APP] = app
        if (target != null) it[Keys.AUTO_REPLY_TARGET] = target
        if (tone != null) it[Keys.AUTO_REPLY_TONE] = tone
        if (duration != null) it[Keys.AUTO_REPLY_DURATION] = duration
    }
    suspend fun setVoiceReadMessages(enabled: Boolean, headphonesOnly: Boolean? = null) = context.dataStore.edit {
        it[Keys.VOICE_READ_MESSAGES] = enabled
        if (headphonesOnly != null) it[Keys.VOICE_READ_HEADPHONES_ONLY] = headphonesOnly
    }
    suspend fun setDailyRecap(enabled: Boolean, hour: Int? = null, minute: Int? = null) = context.dataStore.edit {
        it[Keys.DAILY_RECAP_ENABLED] = enabled
        if (hour != null) it[Keys.DAILY_RECAP_HOUR] = hour.coerceIn(0, 23).toString()
        if (minute != null) it[Keys.DAILY_RECAP_MINUTE] = minute.coerceIn(0, 59).toString()
    }
    suspend fun setLastMoodLabel(mood: String) = context.dataStore.edit {
        it[Keys.LAST_MOOD_LABEL] = mood.ifBlank { "Ready" }.take(24)
    }
    suspend fun setTaskerBridge(enabled: Boolean) = context.dataStore.edit { it[Keys.TASKER_ENABLED] = enabled }
    suspend fun setQuietNights(enabled: Boolean) = context.dataStore.edit { it[Keys.QUIET_NIGHTS] = enabled }
    suspend fun setUseCustomEndpoint(enabled: Boolean) = context.dataStore.edit { it[Keys.CUSTOM_ENDPOINT] = enabled }
    suspend fun setSpeechLanguage(lang: String) = context.dataStore.edit { it[Keys.SPEECH_LANG] = lang }
    suspend fun setVoiceEngine(engine: String) = context.dataStore.edit { it[Keys.VOICE_ENGINE] = engine }
    suspend fun setFloatingMomo(enabled: Boolean) = context.dataStore.edit { it[Keys.FLOATING_MOMO] = enabled }
    suspend fun setSelectedVoice(voiceName: String) = context.dataStore.edit { it[Keys.SELECTED_VOICE_NAME] = voiceName }
    suspend fun setTtsSpeechRate(rate: Float) = context.dataStore.edit { it[Keys.TTS_SPEECH_RATE] = rate.coerceIn(0.6f, 1.6f) }
    suspend fun setTtsPitch(pitch: Float) = context.dataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.7f, 1.4f) }
    suspend fun setAutoSpeakReplies(enabled: Boolean) = context.dataStore.edit { it[Keys.AUTO_SPEAK_REPLIES] = enabled }
    suspend fun setHandsFreeVoiceLoop(enabled: Boolean) = context.dataStore.edit { it[Keys.HANDS_FREE_LOOP] = enabled }
    suspend fun setFloatingBubblePosition(edge: String, yFraction: Float) = context.dataStore.edit {
        it[Keys.FLOATING_BUBBLE_EDGE] = if (edge == "left") "left" else "right"
        it[Keys.FLOATING_BUBBLE_Y] = yFraction.coerceIn(0.12f, 0.82f)
    }

    private object Keys {
        val THEME_ID = stringPreferencesKey("theme_id")
        val MOMO_ACCENT_THEME = stringPreferencesKey("momo_accent_theme")
        val LANGUAGE = stringPreferencesKey("language")
        val SHAKE_ENABLED = booleanPreferencesKey("shake_enabled")
        val SHAKE_STRENGTH = stringPreferencesKey("shake_strength")
        val SHAKE_VIBRATE = booleanPreferencesKey("shake_vibrate")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val WAKE_WORD_PAUSED = booleanPreferencesKey("wake_word_paused")
        val WAKE_NOISE = stringPreferencesKey("wake_noise_profile")
        val AUTO_REPLY_ACTIVE = booleanPreferencesKey("auto_reply_active")
        val AUTO_REPLY_APP = stringPreferencesKey("auto_reply_app")
        val AUTO_REPLY_TARGET = stringPreferencesKey("auto_reply_target")
        val AUTO_REPLY_TONE = stringPreferencesKey("auto_reply_tone")
        val AUTO_REPLY_DURATION = stringPreferencesKey("auto_reply_duration")
        val VOICE_READ_MESSAGES = booleanPreferencesKey("voice_read_messages")
        val VOICE_READ_HEADPHONES_ONLY = booleanPreferencesKey("voice_read_headphones_only")
        val DAILY_RECAP_ENABLED = booleanPreferencesKey("daily_recap_enabled")
        val DAILY_RECAP_HOUR = stringPreferencesKey("daily_recap_hour")
        val DAILY_RECAP_MINUTE = stringPreferencesKey("daily_recap_minute")
        val LAST_MOOD_LABEL = stringPreferencesKey("last_mood_label")
        val TASKER_ENABLED = booleanPreferencesKey("tasker_enabled")
        val QUIET_NIGHTS = booleanPreferencesKey("quiet_nights")
        val CUSTOM_ENDPOINT = booleanPreferencesKey("use_custom_endpoint")
        val SPEECH_LANG = stringPreferencesKey("speech_lang")
        val VOICE_ENGINE = stringPreferencesKey("voice_engine")
        val FLOATING_MOMO = booleanPreferencesKey("floating_momo")
        val SELECTED_VOICE_NAME = stringPreferencesKey("selected_voice_name")
        val TTS_SPEECH_RATE = floatPreferencesKey("tts_speech_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val AUTO_SPEAK_REPLIES = booleanPreferencesKey("auto_speak_replies")
        val HANDS_FREE_LOOP = booleanPreferencesKey("hands_free_voice_loop")
        val FLOATING_BUBBLE_EDGE = stringPreferencesKey("floating_bubble_edge")
        val FLOATING_BUBBLE_Y = floatPreferencesKey("floating_bubble_y_fraction")
    }
}
