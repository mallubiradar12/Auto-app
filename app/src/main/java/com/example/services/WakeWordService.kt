package com.example.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.prefs.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

data class WakeWordMatch(
    val matched: Boolean,
    val wakePhrase: String = "",
    val trailingCommand: String = "",
)

/**
 * Optional foreground microphone listener for "Hey Momo" / "Hey Saarthi".
 * Displays Android's mic indicator & a persistent notification with Pause/Resume and Stop controls.
 */
class WakeWordService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var preferences: AppPreferences

    private var recognizer: SpeechRecognizer? = null
    private var isPaused = false
    private var isDestroyed = false
    private var activeLang = "en-IN"
    @Volatile
    private var quietNightsEnabled = false

    private val restartRunnable = Runnable {
        if (!isDestroyed && !isPaused) {
            beginRecognitionCycle()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(applicationContext)
        startForegroundWithState(paused = false)
        serviceScope.launch {
            val prefs = runCatching { preferences.stateFlow.first() }.getOrNull()
            if (prefs != null) {
                activeLang = when (prefs.language) {
                    "hi" -> "hi-IN"
                    else -> "en-IN"
                }
                isPaused = prefs.wakeWordPaused
                quietNightsEnabled = prefs.quietNightsEnabled
            }
            mainHandler.post {
                _running.value = true
                _paused.value = isPaused
                startForegroundWithState(paused = isPaused)
                if (!isPaused) beginRecognitionCycle()
            }
            preferences.stateFlow.collect { p ->
                quietNightsEnabled = p.quietNightsEnabled
                activeLang = when (p.language) {
                    "hi" -> "hi-IN"
                    else -> "en-IN"
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                isPaused = true
                _paused.value = true
                mainHandler.removeCallbacks(restartRunnable)
                destroyRecognizer()
                serviceScope.launch { runCatching { preferences.setWakeWordPaused(true) } }
                startForegroundWithState(paused = true)
            }
            ACTION_RESUME -> {
                isPaused = false
                _paused.value = false
                serviceScope.launch { runCatching { preferences.setWakeWordPaused(false) } }
                startForegroundWithState(paused = false)
                mainHandler.postDelayed(restartRunnable, 300L)
            }
            ACTION_STOP -> {
                serviceScope.launch {
                    runCatching { preferences.setWakeWord(enabled = false, paused = false) }
                    mainHandler.post { stopSelf() }
                }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (!PermissionUtils.isMicGranted(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                isPaused = false
                _paused.value = false
                serviceScope.launch { runCatching { preferences.setWakeWordPaused(false) } }
                startForegroundWithState(paused = false)
                mainHandler.removeCallbacks(restartRunnable)
                mainHandler.postDelayed(restartRunnable, 250L)
            }
        }
        return START_STICKY
    }

    private fun startForegroundWithState(paused: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Hey Momo wake word",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { setShowBadge(false) }
            )
        }
        val openPending = PendingIntent.getActivity(
            this,
            51,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleActionIntent = Intent(this, WakeWordService::class.java).apply {
            action = if (paused) ACTION_RESUME else ACTION_PAUSE
        }
        val togglePending = PendingIntent.getService(
            this,
            52,
            toggleActionIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopPending = PendingIntent.getService(
            this,
            53,
            Intent(this, WakeWordService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(if (paused) "Hey Momo paused" else "Listening for \"Hey Momo\"")
            .setContentText(
                if (paused) "Tap Resume to listen hands-free again."
                else "Say \"Hey Momo\" or \"Hey Saarthi\" anytime."
            )
            .setContentIntent(openPending)
            .addAction(
                if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (paused) "Resume" else "Pause",
                togglePending,
            )
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            .setOngoing(true)
            .setSilent(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            }.onFailure {
                stopSelf()
            }
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun beginRecognitionCycle() {
        if (isDestroyed || isPaused) return
        if (!PermissionUtils.isMicGranted(this) || !SpeechRecognizer.isRecognitionAvailable(this)) {
            scheduleRestart(5_000L)
            return
        }
        if (SaarthiAccessibilityService.state.value.pausedForSafety) {
            scheduleRestart(4_000L)
            return
        }
        if (isQuietNightBlocked()) {
            scheduleRestart(30_000L)
            return
        }

        destroyRecognizer()
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(this) }.getOrNull() ?: run {
            scheduleRestart(4_000L)
            return
        }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onError(error: Int) {
                val delayMs = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 2_500L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        stopSelf()
                        return
                    }
                    else -> 1_200L
                }
                scheduleRestart(delayMs)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val heard = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                val match = matchWakePhrase(heard)
                if (match.matched && match.trailingCommand.isBlank()) {
                    // Wait slightly for final result in case user keeps speaking their command
                    return
                }
            }

            override fun onResults(results: Bundle?) {
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val match = list.firstNotNullOfOrNull { phrase ->
                    matchWakePhrase(phrase).takeIf { it.matched }
                }
                if (match != null) {
                    onWakeTriggered(match.trailingCommand)
                    scheduleRestart(3_500L)
                } else {
                    scheduleRestart(900L)
                }
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        runCatching { sr.startListening(intent) }.onFailure { scheduleRestart(3_000L) }
    }

    private fun isQuietNightBlocked(): Boolean {
        if (!quietNightsEnabled) return false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return hour >= 23 || hour < 7
    }

    private fun onWakeTriggered(trailingCommand: String) {
        FloatingMomoService.setTaskStatus(this, "Heard \"Hey Momo\"!")
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (trailingCommand.isNotBlank()) {
                putExtra(EXTRA_WAKE_COMMAND, trailingCommand)
            } else {
                putExtra(FloatingMomoService.EXTRA_START_VOICE, true)
            }
        }
        runCatching { startActivity(launch) }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (isDestroyed || isPaused) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun destroyRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    override fun onDestroy() {
        isDestroyed = true
        _running.value = false
        _paused.value = false
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "saarthi_wake_word"
        private const val NOTIF_ID = 9003

        const val ACTION_START = "com.example.wake.START"
        const val ACTION_PAUSE = "com.example.wake.PAUSE"
        const val ACTION_RESUME = "com.example.wake.RESUME"
        const val ACTION_STOP = "com.example.wake.STOP"
        const val EXTRA_WAKE_COMMAND = "extra_wake_command"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private val _paused = MutableStateFlow(false)
        val paused: StateFlow<Boolean> = _paused.asStateFlow()

        private val WAKE_REGEX = Regex(
            """\b(?:hey|hi|hello|ok|okay)\s+(?:momo|saarthi|sarti|bhavishya)\b[,:\s]*(.*)""",
            RegexOption.IGNORE_CASE,
        )

        fun matchWakePhrase(rawTranscript: String): WakeWordMatch {
            val clean = rawTranscript.trim()
            if (clean.isEmpty()) return WakeWordMatch(false)
            val m = WAKE_REGEX.find(clean) ?: return WakeWordMatch(false)
            val trailing = m.groupValues[1].trim()
            val wakeWord = m.value.removeSuffix(m.groupValues[1]).trim().trimEnd(',', ':')
            return WakeWordMatch(
                matched = true,
                wakePhrase = wakeWord,
                trailingCommand = trailing,
            )
        }

        fun start(context: Context) {
            if (!PermissionUtils.isMicGranted(context)) return
            val intent = Intent(context, WakeWordService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { context.startForegroundService(intent) }
            } else {
                runCatching { context.startService(intent) }
            }
        }

        fun pause(context: Context) {
            if (!_running.value) return
            val intent = Intent(context, WakeWordService::class.java).apply { action = ACTION_PAUSE }
            runCatching { context.startService(intent) }
        }

        fun resume(context: Context) {
            if (!_running.value) {
                start(context)
                return
            }
            val intent = Intent(context, WakeWordService::class.java).apply { action = ACTION_RESUME }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, WakeWordService::class.java)) }
        }
    }
}
