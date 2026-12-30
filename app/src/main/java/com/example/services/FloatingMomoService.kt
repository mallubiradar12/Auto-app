package com.example.services

import android.animation.ValueAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.prefs.AppPreferences
import com.example.ui.theme.MomoAccentTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class OverlayBubbleMode {
    IDLE_BRIGHT,
    IDLE_DIMMED,
    DRAGGING,
    MENU_OPEN,
    TASK_RUNNING,
    TASK_PAUSED,
    CELEBRATE,
    ERROR,
}

data class BubbleSnapResult(
    val edge: String, // "left" | "right"
    val targetX: Int,
    val clampedY: Int,
    val yFraction: Float,
)

/**
 * Persistent, edge-snapping, auto-dimming round Momo bubble visible over any app.
 * Features:
 * - Quick menu: Mic, Chat, Explain (Smart Screen Reader), Hide, and Stop when busy
 * - Live Step-by-Step Overlay Mini-Bar with progress, Pause/Resume, and Stop
 * - Visual Task Recorder pill ("Recording • Save • Cancel")
 * - Live Momo accent theme tinting (Gold, Ocean, Emerald, Rose)
 */
class FloatingMomoService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var preferences: AppPreferences

    private var windowManager: WindowManager? = null
    private var rootContainer: LinearLayout? = null
    private var bubbleFrame: FrameLayout? = null
    private var bubbleBg: GradientDrawable? = null
    private var menuContainer: LinearLayout? = null
    private var menuBg: GradientDrawable? = null
    private var stopMenuBtn: LinearLayout? = null
    private var statusBanner: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    // Live Step-by-Step Mini-Bar overlay
    private var miniBarRoot: LinearLayout? = null
    private var miniBarBg: GradientDrawable? = null
    private var miniBarTitle: TextView? = null
    private var miniBarProgress: ProgressBar? = null
    private var miniBarPauseBtn: TextView? = null
    private var miniBarStopBtn: TextView? = null

    private var snapAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null

    private var bubbleSizePx = 0
    private var edgeMarginPx = 0
    private var snappedEdge = "right"
    private var yFraction = 0.38f
    private var mode = OverlayBubbleMode.IDLE_BRIGHT
    private var activeTaskText: String? = null
    private var activeStep = 0
    private var activeMaxSteps = 0
    private var isPaused = false
    private var isRecordingMode = false
    private var menuExpanded = false

    private var accentRingColor = Color.parseColor("#E2AD5E")
    private var accentGlowColor = Color.parseColor("#F4DAA0")

    private val idleDimRunnable = Runnable {
        if (!menuExpanded && activeTaskText == null && !isRecordingMode && mode != OverlayBubbleMode.DRAGGING) {
            setMode(OverlayBubbleMode.IDLE_DIMMED)
        }
    }

    private val menuAutoCollapseRunnable = Runnable {
        if (menuExpanded) {
            toggleMenu(false)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(applicationContext)
        windowManager = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.density
        bubbleSizePx = (56 * density).toInt()
        edgeMarginPx = (8 * density).toInt()

        startForegroundNotification()
        serviceScope.launch {
            val prefs = runCatching { preferences.stateFlow.first() }.getOrNull()
            if (prefs != null && !prefs.floatingMomoEnabled) {
                mainHandler.post { stopSelf() }
                return@launch
            }
            if (prefs != null) {
                snappedEdge = if (prefs.floatingBubbleEdge == "left") "left" else "right"
                yFraction = clampYFraction(prefs.floatingBubbleYFraction)
                applyAccentTheme(prefs.momoAccentTheme)
            }
            mainHandler.post {
                if (bubbleFrame == null) {
                    createAndAttachOverlay()
                }
            }
        }
        // Observe recorded step count live while recording
        serviceScope.launch {
            SaarthiAccessibilityService.recordedSteps.collect { steps ->
                if (isRecordingMode) {
                    mainHandler.post {
                        updateMiniBarForRecording(steps.size)
                    }
                }
            }
        }
    }

    private fun applyAccentTheme(themeId: String) {
        val accent = MomoAccentTheme.fromId(themeId)
        accentRingColor = Color.parseColor(accent.androidRingHex)
        accentGlowColor = Color.parseColor(accent.androidGlowHex)
        mainHandler.post {
            val density = resources.displayMetrics.density
            menuBg?.setStroke((1.5f * density).toInt(), accentRingColor)
            miniBarBg?.setStroke((1.5f * density).toInt(), accentRingColor)
            statusBanner?.setTextColor(accentGlowColor)
            setMode(mode)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE, ACTION_STOP -> {
                val persistOff = intent.action == ACTION_HIDE
                if (persistOff) {
                    serviceScope.launch {
                        runCatching { preferences.setFloatingMomo(false) }
                        mainHandler.post { stopSelf() }
                    }
                } else {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_SHOW -> {
                if (Settings.canDrawOverlays(this)) {
                    if (bubbleFrame == null) createAndAttachOverlay()
                    activeTaskText = null
                    isPaused = false
                    hideMiniBar()
                    setMode(OverlayBubbleMode.IDLE_BRIGHT)
                    scheduleIdleDim()
                } else {
                    stopSelf()
                }
            }
            ACTION_UPDATE_ACCENT -> {
                val id = intent.getStringExtra(EXTRA_ACCENT_ID).orEmpty()
                applyAccentTheme(id)
            }
            ACTION_TASK_STATUS -> {
                val msg = intent.getStringExtra(EXTRA_STATUS)?.trim().orEmpty()
                val step = intent.getIntExtra(EXTRA_STEP, 0)
                val maxSteps = intent.getIntExtra(EXTRA_MAX_STEPS, 0)
                if (msg.isNotEmpty()) {
                    activeTaskText = msg
                    activeStep = step
                    activeMaxSteps = maxSteps
                    isRecordingMode = false
                    statusBanner?.text = msg
                    statusBanner?.visibility = if (menuExpanded) View.VISIBLE else View.GONE
                    val isError = msg.contains("error", true) || msg.contains("fail", true) || msg.contains("couldn't", true)
                    setMode(
                        when {
                            isError -> OverlayBubbleMode.ERROR
                            isPaused -> OverlayBubbleMode.TASK_PAUSED
                            else -> OverlayBubbleMode.TASK_RUNNING
                        }
                    )
                    showOrUpdateMiniBar(msg, step, maxSteps, isPaused)
                }
            }
            ACTION_TASK_PAUSED -> {
                isPaused = intent.getBooleanExtra(EXTRA_PAUSED, false)
                if (activeTaskText != null) {
                    setMode(if (isPaused) OverlayBubbleMode.TASK_PAUSED else OverlayBubbleMode.TASK_RUNNING)
                    showOrUpdateMiniBar(activeTaskText.orEmpty(), activeStep, activeMaxSteps, isPaused)
                }
            }
            ACTION_TASK_DONE -> {
                val hadTask = activeTaskText != null
                activeTaskText = null
                activeStep = 0
                activeMaxSteps = 0
                isPaused = false
                statusBanner?.visibility = View.GONE
                if (!isRecordingMode) hideMiniBar()
                if (menuExpanded) {
                    setMode(OverlayBubbleMode.MENU_OPEN)
                } else if (hadTask) {
                    setMode(OverlayBubbleMode.CELEBRATE)
                    mainHandler.postDelayed({
                        if (activeTaskText == null && !menuExpanded && !isRecordingMode) {
                            setMode(OverlayBubbleMode.IDLE_BRIGHT)
                            scheduleIdleDim()
                        }
                    }, 1_800L)
                } else {
                    setMode(OverlayBubbleMode.IDLE_BRIGHT)
                    scheduleIdleDim()
                }
            }
            ACTION_RECORD_START -> {
                if (Settings.canDrawOverlays(this)) {
                    if (bubbleFrame == null) createAndAttachOverlay()
                    isRecordingMode = true
                    SaarthiAccessibilityService.startRecording()
                    updateMiniBarForRecording(0)
                    setMode(OverlayBubbleMode.TASK_RUNNING)
                }
            }
            ACTION_RECORD_STOP -> {
                isRecordingMode = false
                SaarthiAccessibilityService.cancelRecording()
                hideMiniBar()
                setMode(OverlayBubbleMode.IDLE_BRIGHT)
                scheduleIdleDim()
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post { snapToCurrentEdge(animate = false) }
    }

    private fun startForegroundNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_overlay),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { setShowBadge(false) }
            )
        }
        val chatPending = PendingIntent.getActivity(
            this,
            10,
            buildLaunchIntent(this, startVoice = false),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val micPending = PendingIntent.getActivity(
            this,
            11,
            buildLaunchIntent(this, startVoice = true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val hidePending = PendingIntent.getService(
            this,
            12,
            Intent(this, FloatingMomoService::class.java).apply { action = ACTION_HIDE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Floating Momo is active")
            .setContentText("Tap the bubble for Mic, Explain, Chat, or Hide.")
            .setContentIntent(chatPending)
            .addAction(0, "Mic", micPending)
            .addAction(0, "Hide", hidePending)
            .setOngoing(true)
            .setSilent(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun createAndAttachOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        val density = resources.displayMetrics.density
        val metrics = resources.displayMetrics

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#EE1E1810"))
            setStroke((2 * density).toInt(), accentRingColor)
        }
        bubbleBg = bg

        val bubble = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(bubbleSizePx, bubbleSizePx)
            background = bg
            elevation = 8 * density
            contentDescription = "Floating Momo menu"
        }
        val logo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher_round)
            val pad = (6 * density).toInt()
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            setPadding(pad, pad, pad, pad)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        bubble.addView(logo)
        bubbleFrame = bubble

        val mBg = GradientDrawable().apply {
            setColor(Color.parseColor("#F51E1810"))
            cornerRadius = 26 * density
            setStroke((1.5f * density).toInt(), accentRingColor)
        }
        menuBg = mBg

        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding((6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt())
            background = mBg
            elevation = 10 * density
        }

        val status = TextView(this).apply {
            visibility = View.GONE
            setTextColor(accentGlowColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            setPadding((10 * density).toInt(), (2 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
        }
        statusBanner = status

        val buttonsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        buttonsRow.addView(
            buildMenuButton(
                iconRes = android.R.drawable.ic_btn_speak_now,
                label = "Mic",
                circleColor = Color.parseColor("#BB3B1B"),
                iconTint = Color.WHITE,
            ) {
                toggleMenu(false)
                launchSaarthi(startVoice = true)
            }
        )
        buttonsRow.addView(
            buildMenuButton(
                iconRes = android.R.drawable.ic_menu_info_details,
                label = "Explain",
                circleColor = Color.parseColor("#2A3B4C"),
                iconTint = accentGlowColor,
            ) {
                toggleMenu(false)
                triggerExplainScreen()
            }
        )
        buttonsRow.addView(
            buildMenuButton(
                iconRes = android.R.drawable.stat_notify_chat,
                label = "Chat",
                circleColor = Color.parseColor("#2A2213"),
                iconTint = accentGlowColor,
            ) {
                toggleMenu(false)
                launchSaarthi(startVoice = false)
            }
        )
        buttonsRow.addView(
            buildMenuButton(
                iconRes = android.R.drawable.ic_menu_close_clear_cancel,
                label = "Hide",
                circleColor = Color.parseColor("#33FFFFFF"),
                iconTint = Color.parseColor("#E6FFFFFF"),
            ) {
                toggleMenu(false)
                serviceScope.launch {
                    runCatching { preferences.setFloatingMomo(false) }
                    mainHandler.post { stopSelf() }
                }
            }
        )

        val stopBtn = buildMenuButton(
            iconRes = android.R.drawable.ic_media_pause,
            label = "Stop",
            circleColor = Color.parseColor("#C62828"),
            iconTint = Color.WHITE,
        ) {
            toggleMenu(false)
            TaskControlBus.requestStop()
            TaskNotificationHelper.clearProgress(this)
            activeTaskText = null
            hideMiniBar()
            setMode(OverlayBubbleMode.IDLE_BRIGHT)
            scheduleIdleDim()
        }.apply {
            visibility = if (activeTaskText != null) View.VISIBLE else View.GONE
        }
        stopMenuBtn = stopBtn
        buttonsRow.addView(stopBtn)

        menu.addView(status)
        menu.addView(buttonsRow)
        menuContainer = menu

        rootContainer = container
        rebuildContainerOrder()

        val initialSnap = computeSnapTarget(
            currentX = if (snappedEdge == "left") 0 else metrics.widthPixels,
            currentY = (metrics.heightPixels * yFraction).toInt(),
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            bubbleWidth = bubbleSizePx,
            bubbleHeight = bubbleSizePx,
            edgeMarginPx = edgeMarginPx,
        )
        snappedEdge = initialSnap.edge
        yFraction = initialSnap.yFraction

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialSnap.targetX
            y = initialSnap.clampedY
        }
        layoutParams = params

        attachDragAndTapListener(bubble)
        runCatching { windowManager?.addView(container, params) }
        setMode(if (activeTaskText != null) OverlayBubbleMode.TASK_RUNNING else OverlayBubbleMode.IDLE_BRIGHT)
        scheduleIdleDim()
    }

    private fun triggerExplainScreen() {
        val svc = SaarthiAccessibilityService.instance
        if (svc == null) {
            ScreenReaderAnalyzer.captureFromText(
                appPackage = "",
                rawText = "",
            )
            launchExplainSheet(missingAccessibility = true)
            return
        }
        val (pkg, rawText) = svc.captureReadableTextForExplain()
        if (rawText == "PAUSED_FOR_PAYMENT_SAFETY") {
            ScreenReaderAnalyzer.captureFromText(pkg, "")
        } else {
            ScreenReaderAnalyzer.captureFromText(pkg, rawText)
        }
        launchExplainSheet(missingAccessibility = false)
    }

    private fun launchExplainSheet(missingAccessibility: Boolean) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_EXPLAIN_SCREEN, true)
            putExtra(EXTRA_EXPLAIN_NEEDS_A11Y, missingAccessibility)
        }
        runCatching { startActivity(intent) }
    }

    // ─── Live Step-by-Step Overlay Mini-Bar & Recording Pill ────────────────

    private fun ensureMiniBar() {
        if (miniBarRoot != null || !Settings.canDrawOverlays(this)) return
        val density = resources.displayMetrics.density
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#F21A140D"))
            cornerRadius = 20 * density
            setStroke((1.5f * density).toInt(), accentRingColor)
        }
        miniBarBg = bg

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            elevation = 12 * density
            setPadding((14 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (8 * density).toInt()
            }
        }
        miniBarTitle = title

        val pauseBtn = TextView(this).apply {
            text = "Pause"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = (32 * density).toInt()
            setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            background = GradientDrawable().apply {
                setColor(accentGlowColor)
                cornerRadius = 12 * density
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = (6 * density).toInt() }
            setOnClickListener {
                if (isRecordingMode) {
                    isRecordingMode = false
                    SaarthiAccessibilityService.stopRecording()
                    hideMiniBar()
                    setMode(OverlayBubbleMode.CELEBRATE)
                    val launch = Intent(this@FloatingMomoService, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        putExtra(EXTRA_RECORDED_SAVE, true)
                    }
                    runCatching { startActivity(launch) }
                } else {
                    val nowPaused = TaskControlBus.togglePause()
                    isPaused = nowPaused
                    setMode(if (nowPaused) OverlayBubbleMode.TASK_PAUSED else OverlayBubbleMode.TASK_RUNNING)
                    showOrUpdateMiniBar(activeTaskText.orEmpty(), activeStep, activeMaxSteps, nowPaused)
                    TaskNotificationHelper.notifyTaskStep(
                        this@FloatingMomoService,
                        activeStep.coerceAtLeast(1),
                        activeMaxSteps.coerceAtLeast(1),
                        activeTaskText.orEmpty(),
                        paused = nowPaused,
                    )
                }
            }
        }
        miniBarPauseBtn = pauseBtn

        val stopBtn = TextView(this).apply {
            text = "Stop"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = (32 * density).toInt()
            setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#C62828"))
                cornerRadius = 12 * density
            }
            setOnClickListener {
                if (isRecordingMode) {
                    isRecordingMode = false
                    SaarthiAccessibilityService.cancelRecording()
                    hideMiniBar()
                    setMode(OverlayBubbleMode.IDLE_BRIGHT)
                    scheduleIdleDim()
                } else {
                    TaskControlBus.requestStop()
                    TaskNotificationHelper.clearProgress(this@FloatingMomoService)
                    activeTaskText = null
                    isPaused = false
                    hideMiniBar()
                    setMode(OverlayBubbleMode.IDLE_BRIGHT)
                    scheduleIdleDim()
                }
            }
        }
        miniBarStopBtn = stopBtn

        topRow.addView(title)
        topRow.addView(pauseBtn)
        topRow.addView(stopBtn)

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (4 * density).toInt(),
            ).apply { topMargin = (6 * density).toInt() }
        }
        miniBarProgress = progress

        bar.addView(topRow)
        bar.addView(progress)
        miniBarRoot = bar

        val barWidth = (resources.displayMetrics.widthPixels - (32 * density).toInt()).coerceAtMost((380 * density).toInt())
        val params = WindowManager.LayoutParams(
            barWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (42 * density).toInt()
        }
        runCatching { windowManager?.addView(bar, params) }
    }

    private fun showOrUpdateMiniBar(label: String, step: Int, maxSteps: Int, paused: Boolean) {
        ensureMiniBar()
        val bar = miniBarRoot ?: return
        bar.visibility = View.VISIBLE
        val prefix = if (paused) "Paused • " else if (maxSteps > 0) "Step $step/$maxSteps • " else ""
        miniBarTitle?.text = "$prefix$label".take(64)
        miniBarPauseBtn?.text = if (paused) "Resume" else "Pause"
        miniBarStopBtn?.text = "Stop"
        miniBarProgress?.apply {
            visibility = View.VISIBLE
            if (maxSteps > 0) {
                isIndeterminate = false
                max = maxSteps
                progress = step.coerceIn(0, maxSteps)
            } else {
                isIndeterminate = !paused
            }
        }
    }

    private fun updateMiniBarForRecording(stepCount: Int) {
        ensureMiniBar()
        val bar = miniBarRoot ?: return
        bar.visibility = View.VISIBLE
        miniBarTitle?.text = "Recording task • $stepCount step${if (stepCount == 1) "" else "s"}"
        miniBarPauseBtn?.text = "Save"
        miniBarStopBtn?.text = "Cancel"
        miniBarProgress?.visibility = View.GONE
    }

    private fun hideMiniBar() {
        miniBarRoot?.let {
            runCatching { windowManager?.removeView(it) }
        }
        miniBarRoot = null
    }

    private fun buildMenuButton(
        iconRes: Int,
        label: String,
        circleColor: Int,
        iconTint: Int,
        onClick: () -> Unit,
    ): LinearLayout {
        val density = resources.displayMetrics.density
        val minW = (50 * density).toInt()
        val minH = (52 * density).toInt()
        val circleSz = (32 * density).toInt()

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumWidth = minW
            minimumHeight = minH
            setPadding((5 * density).toInt(), (4 * density).toInt(), (5 * density).toInt(), (4 * density).toInt())
            isClickable = true
            isFocusable = true
            contentDescription = label

            val circle = FrameLayout(this@FloatingMomoService).apply {
                layoutParams = LinearLayout.LayoutParams(circleSz, circleSz)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(circleColor)
                }
            }
            val icon = ImageView(this@FloatingMomoService).apply {
                setImageResource(iconRes)
                setColorFilter(iconTint)
                val pad = (7 * density).toInt()
                setPadding(pad, pad, pad, pad)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            }
            circle.addView(icon)

            val tv = TextView(this@FloatingMomoService).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, (2 * density).toInt(), 0, 0)
            }

            addView(circle)
            addView(tv)
            setOnClickListener { onClick() }
        }
    }

    private fun rebuildContainerOrder() {
        val container = rootContainer ?: return
        val bubble = bubbleFrame ?: return
        val menu = menuContainer ?: return
        val density = resources.displayMetrics.density
        val gap = (8 * density).toInt()

        container.removeAllViews()
        val menuParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        if (snappedEdge == "left") {
            menuParams.marginStart = gap
            container.addView(bubble)
            container.addView(menu, menuParams)
        } else {
            menuParams.marginEnd = gap
            container.addView(menu, menuParams)
            container.addView(bubble)
        }
    }

    private fun attachDragAndTapListener(target: View) {
        val density = resources.displayMetrics.density
        val tapSlop = 8 * density
        var startRawX = 0f
        var startRawY = 0f
        var startWinX = 0
        var startWinY = 0
        var moved = false

        target.setOnTouchListener { _, event ->
            val params = layoutParams ?: return@setOnTouchListener false
            val container = rootContainer ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    mainHandler.removeCallbacks(idleDimRunnable)
                    mainHandler.removeCallbacks(menuAutoCollapseRunnable)
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startWinX = params.x
                    startWinY = params.y
                    moved = false
                    setMode(if (activeTaskText != null) OverlayBubbleMode.TASK_RUNNING else OverlayBubbleMode.IDLE_BRIGHT)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startRawX
                    val dy = event.rawY - startRawY
                    if (!moved && (abs(dx) > tapSlop || abs(dy) > tapSlop)) {
                        moved = true
                        if (menuExpanded) {
                            toggleMenu(false)
                        }
                        setMode(OverlayBubbleMode.DRAGGING)
                    }
                    if (moved) {
                        val metrics = resources.displayMetrics
                        params.x = (startWinX + dx.toInt()).coerceIn(0, (metrics.widthPixels - bubbleSizePx).coerceAtLeast(0))
                        params.y = clampYPixel(startWinY + dy.toInt(), metrics.heightPixels, bubbleSizePx)
                        runCatching { windowManager?.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!moved && event.actionMasked == MotionEvent.ACTION_UP) {
                        toggleMenu(!menuExpanded)
                    } else {
                        snapToNearestEdgeAndSave()
                        setMode(if (activeTaskText != null) OverlayBubbleMode.TASK_RUNNING else OverlayBubbleMode.IDLE_BRIGHT)
                        scheduleIdleDim()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun toggleMenu(open: Boolean) {
        val menu = menuContainer ?: return
        val params = layoutParams ?: return
        val container = rootContainer ?: return
        mainHandler.removeCallbacks(menuAutoCollapseRunnable)
        mainHandler.removeCallbacks(idleDimRunnable)
        menuExpanded = open
        if (open) {
            rebuildContainerOrder()
            statusBanner?.visibility = if (!activeTaskText.isNullOrBlank()) View.VISIBLE else View.GONE
            statusBanner?.text = activeTaskText.orEmpty()
            menu.visibility = View.VISIBLE
            menu.alpha = 0f
            menu.scaleX = 0.88f
            menu.scaleY = 0.88f
            menu.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .start()
            setMode(if (activeTaskText != null) OverlayBubbleMode.TASK_RUNNING else OverlayBubbleMode.MENU_OPEN)
            if (snappedEdge == "right") {
                container.post {
                    val metrics = resources.displayMetrics
                    val totalW = container.width.takeIf { it > 0 } ?: (bubbleSizePx + (240 * resources.displayMetrics.density).toInt())
                    params.x = (metrics.widthPixels - totalW - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                    runCatching { windowManager?.updateViewLayout(container, params) }
                }
            }
            mainHandler.postDelayed(menuAutoCollapseRunnable, MENU_AUTO_CLOSE_MS)
        } else {
            menu.visibility = View.GONE
            snapToCurrentEdge(animate = false)
            setMode(if (activeTaskText != null) OverlayBubbleMode.TASK_RUNNING else OverlayBubbleMode.IDLE_BRIGHT)
            scheduleIdleDim()
        }
    }

    private fun snapToNearestEdgeAndSave() {
        val params = layoutParams ?: return
        val metrics = resources.displayMetrics
        val result = computeSnapTarget(
            currentX = params.x,
            currentY = params.y,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            bubbleWidth = bubbleSizePx,
            bubbleHeight = bubbleSizePx,
            edgeMarginPx = edgeMarginPx,
        )
        snappedEdge = result.edge
        yFraction = result.yFraction
        animateWindowPosition(result.targetX, result.clampedY)
        rebuildContainerOrder()
        serviceScope.launch {
            runCatching { preferences.setFloatingBubblePosition(result.edge, result.yFraction) }
        }
    }

    private fun snapToCurrentEdge(animate: Boolean) {
        val params = layoutParams ?: return
        val container = rootContainer ?: return
        val metrics = resources.displayMetrics
        val targetX = if (snappedEdge == "left") edgeMarginPx else (metrics.widthPixels - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val targetY = clampYPixel((metrics.heightPixels * yFraction).toInt(), metrics.heightPixels, bubbleSizePx)
        if (animate) {
            animateWindowPosition(targetX, targetY)
        } else {
            params.x = targetX
            params.y = targetY
            runCatching { windowManager?.updateViewLayout(container, params) }
        }
    }

    private fun animateWindowPosition(targetX: Int, targetY: Int) {
        val params = layoutParams ?: return
        val container = rootContainer ?: return
        val startX = params.x
        val startY = params.y
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                params.x = (startX + (targetX - startX) * f).toInt()
                params.y = (startY + (targetY - startY) * f).toInt()
                runCatching { windowManager?.updateViewLayout(container, params) }
            }
            start()
        }
    }

    private fun setMode(next: OverlayBubbleMode) {
        mode = next
        val container = rootContainer ?: return
        val bg = bubbleBg ?: return
        val density = resources.displayMetrics.density

        val targetAlpha = when (next) {
            OverlayBubbleMode.IDLE_DIMMED -> IDLE_DIM_ALPHA
            else -> 1f
        }
        container.animate().alpha(targetAlpha).setDuration(260L).start()

        stopMenuBtn?.visibility = if (activeTaskText != null) View.VISIBLE else View.GONE

        when (next) {
            OverlayBubbleMode.TASK_RUNNING -> {
                bg.setStroke((3 * density).toInt(), accentGlowColor)
                startPulse()
            }
            OverlayBubbleMode.TASK_PAUSED -> {
                stopPulse()
                bg.setStroke((3 * density).toInt(), Color.parseColor("#FFB74D"))
            }
            OverlayBubbleMode.CELEBRATE -> {
                bg.setStroke((3.5f * density).toInt(), Color.parseColor("#FFD166"))
                startPulse()
            }
            OverlayBubbleMode.ERROR -> {
                stopPulse()
                bg.setStroke((3 * density).toInt(), Color.parseColor("#FF9285"))
            }
            else -> {
                stopPulse()
                bg.setStroke((2 * density).toInt(), accentRingColor)
            }
        }
    }

    private fun startPulse() {
        val bubble = bubbleFrame ?: return
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator = ValueAnimator.ofFloat(1f, 1.07f, 1f).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { anim ->
                val s = anim.animatedValue as Float
                bubble.scaleX = s
                bubble.scaleY = s
            }
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        bubbleFrame?.scaleX = 1f
        bubbleFrame?.scaleY = 1f
    }

    private fun scheduleIdleDim() {
        mainHandler.removeCallbacks(idleDimRunnable)
        if (!menuExpanded && activeTaskText == null && !isRecordingMode) {
            mainHandler.postDelayed(idleDimRunnable, IDLE_DIM_DELAY_MS)
        }
    }

    private fun launchSaarthi(startVoice: Boolean) {
        runCatching { startActivity(buildLaunchIntent(this, startVoice)) }
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        snapAnimator?.cancel()
        stopPulse()
        hideMiniBar()
        rootContainer?.let { runCatching { windowManager?.removeView(it) } }
        rootContainer = null
        bubbleFrame = null
        menuContainer = null
        serviceScope.cancel()
    }

    companion object {
        private const val CHANNEL_ID = "saarthi_overlay"
        private const val NOTIF_ID = 9002
        const val IDLE_DIM_DELAY_MS = 3_500L
        const val IDLE_DIM_ALPHA = 0.48f
        private const val MENU_AUTO_CLOSE_MS = 6_000L

        const val ACTION_SHOW = "com.example.floating.SHOW"
        const val ACTION_HIDE = "com.example.floating.HIDE"
        const val ACTION_STOP = "com.example.floating.STOP"
        const val ACTION_TASK_STATUS = "com.example.floating.TASK_STATUS"
        const val ACTION_TASK_PAUSED = "com.example.floating.TASK_PAUSED"
        const val ACTION_TASK_DONE = "com.example.floating.TASK_DONE"
        const val ACTION_UPDATE_ACCENT = "com.example.floating.UPDATE_ACCENT"
        const val ACTION_RECORD_START = "com.example.floating.RECORD_START"
        const val ACTION_RECORD_STOP = "com.example.floating.RECORD_STOP"

        const val EXTRA_STATUS = "status_text"
        const val EXTRA_STEP = "step_index"
        const val EXTRA_MAX_STEPS = "max_steps"
        const val EXTRA_PAUSED = "is_paused"
        const val EXTRA_ACCENT_ID = "accent_id"
        const val EXTRA_START_VOICE = "extra_start_voice"
        const val EXTRA_EXPLAIN_SCREEN = "extra_explain_screen"
        const val EXTRA_EXPLAIN_NEEDS_A11Y = "extra_explain_needs_a11y"
        const val EXTRA_RECORDED_SAVE = "extra_recorded_save"

        fun clampYFraction(raw: Float): Float = raw.coerceIn(0.12f, 0.82f)

        fun clampYPixel(rawY: Int, screenHeight: Int, bubbleHeight: Int): Int {
            val minY = (screenHeight * 0.12f).toInt()
            val maxY = (screenHeight * 0.82f).toInt().coerceAtLeast(minY)
            return rawY.coerceIn(minY, (maxY - bubbleHeight).coerceAtLeast(minY))
        }

        fun computeSnapTarget(
            currentX: Int,
            currentY: Int,
            screenWidth: Int,
            screenHeight: Int,
            bubbleWidth: Int,
            bubbleHeight: Int,
            edgeMarginPx: Int,
        ): BubbleSnapResult {
            val center = currentX + bubbleWidth / 2
            val isLeft = center < screenWidth / 2
            val edge = if (isLeft) "left" else "right"
            val targetX = if (isLeft) edgeMarginPx else (screenWidth - bubbleWidth - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            val clampedY = clampYPixel(currentY, screenHeight, bubbleHeight)
            val frac = if (screenHeight > 0) clampYFraction(clampedY.toFloat() / screenHeight.toFloat()) else 0.38f
            return BubbleSnapResult(
                edge = edge,
                targetX = targetX,
                clampedY = clampedY,
                yFraction = frac,
            )
        }

        fun buildLaunchIntent(context: Context, startVoice: Boolean): Intent {
            return Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (startVoice) putExtra(EXTRA_START_VOICE, true)
            }
        }

        fun showPersistent(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            sendServiceAction(context, Intent(context, FloatingMomoService::class.java).apply { action = ACTION_SHOW })
        }

        fun setTaskStatus(context: Context, statusText: String, step: Int = 0, maxSteps: Int = 0) {
            if (!Settings.canDrawOverlays(context)) return
            sendServiceAction(
                context,
                Intent(context, FloatingMomoService::class.java).apply {
                    action = ACTION_TASK_STATUS
                    putExtra(EXTRA_STATUS, statusText)
                    putExtra(EXTRA_STEP, step)
                    putExtra(EXTRA_MAX_STEPS, maxSteps)
                }
            )
        }

        fun setPaused(context: Context, paused: Boolean) {
            if (!Settings.canDrawOverlays(context)) return
            sendServiceAction(
                context,
                Intent(context, FloatingMomoService::class.java).apply {
                    action = ACTION_TASK_PAUSED
                    putExtra(EXTRA_PAUSED, paused)
                }
            )
        }

        fun clearTaskStatus(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            sendServiceAction(context, Intent(context, FloatingMomoService::class.java).apply { action = ACTION_TASK_DONE })
        }

        fun updateAccent(context: Context, accentId: String) {
            if (!Settings.canDrawOverlays(context)) return
            sendServiceAction(
                context,
                Intent(context, FloatingMomoService::class.java).apply {
                    action = ACTION_UPDATE_ACCENT
                    putExtra(EXTRA_ACCENT_ID, accentId)
                }
            )
        }

        fun startRecordingOverlay(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            sendServiceAction(context, Intent(context, FloatingMomoService::class.java).apply { action = ACTION_RECORD_START })
        }

        fun stopRecordingOverlay(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            sendServiceAction(context, Intent(context, FloatingMomoService::class.java).apply { action = ACTION_RECORD_STOP })
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingMomoService::class.java))
        }

        private fun sendServiceAction(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { context.startForegroundService(intent) }
            } else {
                runCatching { context.startService(intent) }
            }
        }
    }
}
