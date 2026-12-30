package com.example.services

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class BuiltInVoiceProfile(
    val id: String,
    val name: String,
    val subtitle: String,
    val localeTag: String,
    val genderHint: String, // "female" | "male" | "neutral"
    val basePitch: Float,
    val baseRate: Float,
    val sampleEnglish: String,
    val sampleHindi: String,
)

data class TtsVoiceOption(
    val id: String,
    val displayName: String,
    val localeTag: String,
    val languageLabel: String,
    val isOffline: Boolean,
    val quality: Int,
)

data class VoiceUiState(
    val listening: Boolean = false,
    val partialText: String = "",
    val speaking: Boolean = false,
    val ttsReady: Boolean = false,
    val selectedVoiceId: String = VoiceEngine.DEFAULT_VOICE_ID,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val error: String? = null,
)

class VoiceEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var onSpeakDoneCallback: (() -> Unit)? = null
    private var rawVoices: List<Voice> = emptyList()

    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<TtsVoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<TtsVoiceOption>> = _availableVoices.asStateFlow()

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            mainHandler.post {
                                _state.value = _state.value.copy(speaking = true)
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                _state.value = _state.value.copy(speaking = false)
                                val cb = onSpeakDoneCallback
                                onSpeakDoneCallback = null
                                cb?.invoke()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post {
                                _state.value = _state.value.copy(speaking = false)
                                onSpeakDoneCallback = null
                            }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            mainHandler.post {
                                _state.value = _state.value.copy(speaking = false)
                                onSpeakDoneCallback = null
                            }
                        }
                    })
                    refreshVoices()
                    applyCurrentSettings()
                }
                mainHandler.post {
                    _state.value = _state.value.copy(ttsReady = ttsReady)
                }
            }
        }
    }

    fun refreshVoices() {
        val engine = tts ?: return
        if (!ttsReady) return
        val voices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        rawVoices = voices
        _availableVoices.value = buildVoiceOptions(voices)
    }

    fun applyVoiceSettings(voiceId: String, speechRate: Float, pitch: Float) {
        val resolvedId = voiceId.ifBlank { DEFAULT_VOICE_ID }
        val safeRate = speechRate.coerceIn(0.6f, 1.6f)
        val safePitch = pitch.coerceIn(0.7f, 1.4f)
        _state.value = _state.value.copy(
            selectedVoiceId = resolvedId,
            speechRate = safeRate,
            pitch = safePitch,
        )
        applyCurrentSettings()
    }

    private fun applyCurrentSettings() {
        val engine = tts ?: return
        if (!ttsReady) return
        val s = _state.value
        val preset = findBuiltInVoice(s.selectedVoiceId)
        if (preset != null) {
            applyBuiltInProfileToEngine(engine, preset, s.speechRate, s.pitch)
        } else {
            runCatching { engine.setSpeechRate(s.speechRate) }
            runCatching { engine.setPitch(s.pitch) }
            val match = rawVoices.firstOrNull { it.name == s.selectedVoiceId }
                ?: runCatching { engine.voices?.firstOrNull { it.name == s.selectedVoiceId } }.getOrNull()
            if (match != null) {
                runCatching { engine.voice = match }
            }
        }
    }

    private fun applyBuiltInProfileToEngine(
        engine: TextToSpeech,
        preset: BuiltInVoiceProfile,
        userRateMultiplier: Float,
        userPitchMultiplier: Float,
    ) {
        val targetLocale = Locale.forLanguageTag(preset.localeTag)
        val voicesPool = if (rawVoices.isNotEmpty()) {
            rawVoices
        } else {
            runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        }

        // Always choose the best voice for the preset's own locale (never phone system language).
        val bestVoice = pickBestVoiceForPreset(voicesPool, preset)
        if (bestVoice != null) {
            runCatching { engine.voice = bestVoice }
        } else {
            val langResult = runCatching { engine.setLanguage(targetLocale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                // Fall back to English (US/IN) rather than the phone's system language, keeping pitch/rate distinct.
                val fallbackLocale = if (preset.localeTag.startsWith("hi")) Locale("en", "IN") else Locale.US
                val fbRes = runCatching { engine.setLanguage(fallbackLocale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                if (fbRes == TextToSpeech.LANG_MISSING_DATA || fbRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                    runCatching { engine.setLanguage(Locale.US) }
                }
            }
        }

        val finalRate = (preset.baseRate * userRateMultiplier).coerceIn(0.6f, 1.8f)
        val finalPitch = (preset.basePitch * userPitchMultiplier).coerceIn(0.6f, 1.6f)
        runCatching { engine.setSpeechRate(finalRate) }
        runCatching { engine.setPitch(finalPitch) }
    }

    fun startListening(languageCode: String = "en-IN", onFinalResult: (String) -> Unit) {
        stopSpeaking()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = _state.value.copy(
                listening = false,
                error = "Speech recognition is not available. Check Google app / Speech Services on your phone.",
            )
            return
        }
        mainHandler.post {
            destroyRecognizer()
            val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
            if (sr == null) {
                _state.value = _state.value.copy(listening = false, error = "Could not start microphone listener.")
                return@post
            }
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.value = _state.value.copy(listening = true, partialText = "", error = null)
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _state.value = _state.value.copy(listening = false)
                }

                override fun onError(error: Int) {
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Tap mic and try again."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard. Tap mic to try again."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Check internet or offline speech pack."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic is busy, please try again."
                        else -> "Voice input stopped."
                    }
                    _state.value = _state.value.copy(listening = false, partialText = "", error = msg)
                }

                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty().trim()
                    _state.value = _state.value.copy(listening = false, partialText = "", error = null)
                    if (text.isNotEmpty()) onFinalResult(text)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    _state.value = _state.value.copy(partialText = text)
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            // Derive recognition locale from the selected built-in voice or app language (NOT phone language).
            val activePreset = findBuiltInVoice(_state.value.selectedVoiceId)
            val localeTag = when {
                languageCode == "hi" -> "hi-IN"
                languageCode == "hi-Latn" -> "en-IN"
                languageCode == "en" && activePreset != null -> activePreset.localeTag
                else -> "en-IN"
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }
            runCatching { sr.startListening(intent) }.onFailure {
                _state.value = _state.value.copy(listening = false, error = "Failed to start listening: ${it.localizedMessage}")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            _state.value = _state.value.copy(listening = false)
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun speak(
        text: String,
        languageCode: String = "en",
        voiceIdOverride: String? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        val clean = sanitizeForSpeech(text)
        if (!ttsReady || clean.isBlank()) {
            onFinished?.invoke()
            return
        }
        val engine = tts ?: run {
            onFinished?.invoke()
            return
        }

        val targetVoiceId = (voiceIdOverride ?: _state.value.selectedVoiceId).ifBlank { DEFAULT_VOICE_ID }
        val preset = findBuiltInVoice(targetVoiceId)

        if (preset != null) {
            applyBuiltInProfileToEngine(engine, preset, _state.value.speechRate, _state.value.pitch)
        } else {
            val selectedVoice = rawVoices.firstOrNull { it.name == targetVoiceId }
                ?: runCatching { engine.voices?.firstOrNull { it.name == targetVoiceId } }.getOrNull()
            if (selectedVoice != null) {
                runCatching { engine.voice = selectedVoice }
            } else {
                // Fallback strictly to app language (not phone language).
                val locale = when (languageCode) {
                    "hi" -> Locale("hi", "IN")
                    "hi-Latn" -> Locale("en", "IN")
                    else -> Locale("en", "IN")
                }
                val res = runCatching { engine.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    runCatching { engine.setLanguage(Locale.US) }
                }
            }
            runCatching { engine.setSpeechRate(_state.value.speechRate) }
            runCatching { engine.setPitch(_state.value.pitch) }
        }

        onSpeakDoneCallback = onFinished
        _state.value = _state.value.copy(speaking = true)
        engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "saarthi_${System.currentTimeMillis()}")
    }

    fun stopSpeaking() {
        onSpeakDoneCallback = null
        runCatching { tts?.stop() }
        _state.value = _state.value.copy(speaking = false)
    }

    private fun destroyRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    fun release() {
        onSpeakDoneCallback = null
        mainHandler.post {
            destroyRecognizer()
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
        }
    }

    companion object {
        const val DEFAULT_VOICE_ID = "preset_momo_classic"

        val BUILT_IN_VOICES: List<BuiltInVoiceProfile> = listOf(
            BuiltInVoiceProfile(
                id = "preset_momo_classic",
                name = "Momo Classic",
                subtitle = "Balanced • Indian English",
                localeTag = "en-IN",
                genderHint = "neutral",
                basePitch = 1.04f,
                baseRate = 1.0f,
                sampleEnglish = "Hi! I am Momo Classic, ready to help on your phone.",
                sampleHindi = "नमस्ते! मैं मोमो क्लासिक हूँ, आपकी मदद के लिए तैयार हूँ।",
            ),
            BuiltInVoiceProfile(
                id = "preset_ananya_warm",
                name = "Ananya Warm",
                subtitle = "Soft & friendly • Indian English",
                localeTag = "en-IN",
                genderHint = "female",
                basePitch = 1.16f,
                baseRate = 0.96f,
                sampleEnglish = "Hello! I am Ananya, here to make every task easy for you.",
                sampleHindi = "नमस्ते! मैं अनन्या हूँ, आपका हर काम आसान बनाने के लिए तैयार हूँ।",
            ),
            BuiltInVoiceProfile(
                id = "preset_aarav_deep",
                name = "Aarav Deep",
                subtitle = "Confident & deep • Indian English",
                localeTag = "en-IN",
                genderHint = "male",
                basePitch = 0.84f,
                baseRate = 0.98f,
                sampleEnglish = "Hey! I am Aarav. Tell me what you want to do next.",
                sampleHindi = "नमस्ते! मैं आरव हूँ, बताइए आज क्या करना है।",
            ),
            BuiltInVoiceProfile(
                id = "preset_riya_bright",
                name = "Riya Bright",
                subtitle = "Lively & crisp • Global English",
                localeTag = "en-US",
                genderHint = "female",
                basePitch = 1.20f,
                baseRate = 1.06f,
                sampleEnglish = "Hi there! I am Riya, fast and ready to get things done!",
                sampleHindi = "हाय! मैं रिया हूँ, फटाफट काम करने के लिए तैयार!",
            ),
            BuiltInVoiceProfile(
                id = "preset_kabir_calm",
                name = "Kabir Calm",
                subtitle = "Steady & relaxed • British English",
                localeTag = "en-GB",
                genderHint = "male",
                basePitch = 0.88f,
                baseRate = 0.92f,
                sampleEnglish = "Hello, I am Kabir. Take it easy, I will handle your phone tasks.",
                sampleHindi = "नमस्ते, मैं कबीर हूँ। निश्चिंत रहें, मैं आपका काम संभाल लूँगा।",
            ),
            BuiltInVoiceProfile(
                id = "preset_meera_hindi",
                name = "Meera Hindi",
                subtitle = "Soft & clear • Hindi (India)",
                localeTag = "hi-IN",
                genderHint = "female",
                basePitch = 1.14f,
                baseRate = 0.96f,
                sampleEnglish = "Namaste! I am Meera, speaking clearly in Hindi style.",
                sampleHindi = "नमस्ते! मैं मीरा हूँ, हिंदी में आपकी मदद करने के लिए तैयार हूँ।",
            ),
            BuiltInVoiceProfile(
                id = "preset_vikram_hindi",
                name = "Vikram Hindi",
                subtitle = "Deep & steady • Hindi (India)",
                localeTag = "hi-IN",
                genderHint = "male",
                basePitch = 0.82f,
                baseRate = 0.95f,
                sampleEnglish = "Namaste! I am Vikram, ready to work on your phone.",
                sampleHindi = "नमस्ते! मैं विक्रम हूँ, आपके फ़ोन के सारे काम करने को तैयार हूँ।",
            ),
            BuiltInVoiceProfile(
                id = "preset_nova_fast",
                name = "Nova Express",
                subtitle = "Quick assistant • Global English",
                localeTag = "en-US",
                genderHint = "neutral",
                basePitch = 1.08f,
                baseRate = 1.18f,
                sampleEnglish = "Nova online. Give me a command and I will execute it right away.",
                sampleHindi = "नोवा ऑनलाइन। आदेश दीजिए, अभी पूरा कर दूँगी।",
            ),
        )

        fun findBuiltInVoice(id: String): BuiltInVoiceProfile? {
            if (id.isBlank()) return BUILT_IN_VOICES.first()
            return BUILT_IN_VOICES.firstOrNull { it.id == id }
        }

        fun displayNameForVoiceId(id: String, deviceVoices: List<TtsVoiceOption>): String {
            findBuiltInVoice(id)?.let { return "${it.name} (${it.subtitle})" }
            deviceVoices.firstOrNull { it.id == id }?.let { return it.displayName }
            return BUILT_IN_VOICES.first().let { "${it.name} (${it.subtitle})" }
        }

        fun sanitizeForSpeech(raw: String): String {
            return raw
                .replace(Regex("<<<UNTRUSTED_DATA[\\s\\S]*?<<<END_UNTRUSTED_DATA>>>"), "")
                .replace(Regex("<<<[\\s\\S]*?>>>"), "")
                .replace(Regex("```[\\s\\S]*?```"), " ")
                .replace(Regex("[*#`_~>]+"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(1200)
        }

        fun formatVoiceLabel(rawName: String, localeTag: String, isOffline: Boolean, index: Int): String {
            val loc = Locale.forLanguageTag(localeTag)
            val langLabel = buildString {
                append(loc.getDisplayLanguage(Locale.ENGLISH).ifBlank { localeTag })
                val country = loc.getDisplayCountry(Locale.ENGLISH)
                if (country.isNotBlank()) append(" ($country)")
            }
            val lower = rawName.lowercase()
            val hint = when {
                "female" in lower || lower.endsWith("-x-ene") || lower.endsWith("-x-hid") || lower.endsWith("-x-iah") -> "Soft"
                "male" in lower || lower.endsWith("-x-end") || lower.endsWith("-x-hia") || lower.endsWith("-x-iag") -> "Deep"
                else -> "Voice $index"
            }
            val mode = if (isOffline) "Offline" else "Online"
            return "$langLabel • $hint ($mode)"
        }

        private fun pickBestVoiceForPreset(voices: List<Voice>, preset: BuiltInVoiceProfile): Voice? {
            if (voices.isEmpty()) return null
            val targetParts = preset.localeTag.lowercase().split("-")
            val targetLang = targetParts.firstOrNull().orEmpty()
            val targetCountry = targetParts.getOrNull(1).orEmpty()

            fun score(v: Voice): Int {
                val lang = v.locale?.language?.lowercase().orEmpty()
                val country = v.locale?.country?.lowercase().orEmpty()
                val name = v.name.lowercase()
                var s = 0
                if (lang == targetLang && country == targetCountry) s += 100
                else if (lang == targetLang) s += 60
                else if (lang == "en" && targetLang == "en") s += 30
                else return -1

                if (!v.isNetworkConnectionRequired) s += 20
                s += (v.quality / 100).coerceIn(0, 10)

                val matchesFemale = "female" in name || "-x-ene" in name || "-x-hid" in name || "-x-iah" in name || "-x-sfg" in name || "-x-enc" in name
                val matchesMale = "male" in name || "-x-end" in name || "-x-hia" in name || "-x-iag" in name || "-x-iob" in name || "-x-iom" in name
                if (preset.genderHint == "female" && matchesFemale) s += 15
                if (preset.genderHint == "male" && matchesMale) s += 15
                return s
            }

            return voices
                .map { it to score(it) }
                .filter { it.second >= 0 }
                .maxByOrNull { it.second }
                ?.first
        }

        private fun buildVoiceOptions(voices: List<Voice>): List<TtsVoiceOption> {
            val grouped = voices
                .filter { v -> v.locale?.language?.isNotBlank() == true }
                .sortedWith(
                    compareByDescending<Voice> {
                        val lang = it.locale.language.lowercase()
                        val country = it.locale.country.uppercase()
                        when {
                            lang == "hi" && country == "IN" -> 4
                            lang == "en" && country == "IN" -> 3
                            lang == "en" && country == "US" -> 2
                            lang == "en" -> 1
                            else -> 0
                        }
                    }
                        .thenByDescending { !it.isNetworkConnectionRequired }
                        .thenByDescending { it.quality }
                        .thenBy { it.name }
                )
            val perLocaleCount = mutableMapOf<String, Int>()
            return grouped.map { v ->
                val tag = v.locale.toLanguageTag()
                val idx = (perLocaleCount[tag] ?: 0) + 1
                perLocaleCount[tag] = idx
                val offline = !v.isNetworkConnectionRequired
                val loc = Locale.forLanguageTag(tag)
                val langDisplay = buildString {
                    append(loc.getDisplayLanguage(Locale.ENGLISH).ifBlank { tag })
                    val country = loc.getDisplayCountry(Locale.ENGLISH)
                    if (country.isNotBlank()) append(" ($country)")
                }
                TtsVoiceOption(
                    id = v.name,
                    displayName = formatVoiceLabel(v.name, tag, offline, idx),
                    localeTag = tag,
                    languageLabel = langDisplay,
                    isOffline = offline,
                    quality = v.quality,
                )
            }
        }
    }
}
