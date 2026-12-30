package com.example.services

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.agent.SafetyGuard
import com.example.data.local.RecordedStep
import com.example.data.local.RecordedTaskStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ScreenNode(
    val id: String,
    val text: String,
    val role: String,
    val clickable: Boolean,
    val editable: Boolean,
    val enabled: Boolean,
    val bounds: Rect,
    val scrollable: Boolean = false,
    val viewHint: String = "",
)

data class AccessibilitySnapshot(
    val serviceConnected: Boolean = false,
    val activePackage: String = "",
    val pausedForSafety: Boolean = false,
    val nodes: List<ScreenNode> = emptyList(),
)

class SaarthiAccessibilityService : AccessibilityService() {

    private var lastNodesMap = mutableMapOf<String, AccessibilityNodeInfo>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _state.value = _state.value.copy(serviceConnected = true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName) {
            val isPayment = SafetyGuard.isBankingOrPaymentPackage(pkg)
            if (isPayment && !_state.value.pausedForSafety) {
                notifySafetyPause(pkg)
            }
            _state.value = _state.value.copy(
                activePackage = pkg,
                pausedForSafety = isPayment,
            )

            // Safe Visual Task Recorder capture (never records banking/payment apps or passwords)
            if (_isRecording.value && !isPayment && event != null) {
                when (event.eventType) {
                    AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                        val src = event.source
                        val label = (src?.let { extractNodeLabel(it) }
                            ?: event.text.joinToString(" ").trim()
                            ?: "").take(60)
                        if (label.isNotBlank() &&
                            !SafetyGuard.containsSensitiveCredential(label) &&
                            !SafetyGuard.requiresExplicitPaymentOrDestructiveConfirmation(label)
                        ) {
                            appendRecordedStep(
                                RecordedStep(
                                    action = "tap",
                                    targetLabel = label,
                                    appPackage = pkg,
                                )
                            )
                        }
                    }
                    AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                        val src = event.source
                        if (src != null && !src.isPassword) {
                            val hint = extractNodeLabel(src).take(50)
                            val txt = event.text.joinToString(" ").trim()
                            if (txt.isNotBlank() && !SafetyGuard.containsSensitiveCredential(txt)) {
                                appendRecordedStep(
                                    RecordedStep(
                                        action = "input",
                                        targetLabel = hint.ifBlank { "text box" },
                                        appPackage = pkg,
                                        textValue = txt.take(60),
                                    )
                                )
                            }
                        }
                    }
                    AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                        val last = _recordedSteps.value.lastOrNull()
                        if (last?.action != "scroll" || System.currentTimeMillis() - last.timestampMillis > 1800L) {
                            appendRecordedStep(
                                RecordedStep(
                                    action = "scroll",
                                    targetLabel = "down",
                                    appPackage = pkg,
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private fun appendRecordedStep(step: RecordedStep) {
        val current = _recordedSteps.value.toMutableList()
        val prev = current.lastOrNull()
        // Collapse consecutive edits into the same text field
        if (step.action == "input" && prev?.action == "input" && prev.appPackage == step.appPackage && prev.targetLabel == step.targetLabel) {
            current[current.lastIndex] = step
        } else {
            // Skip immediate duplicate taps within 700ms
            if (prev != null && prev.action == step.action && prev.targetLabel == step.targetLabel &&
                step.timestampMillis - prev.timestampMillis < 700L
            ) return
            current.add(step)
        }
        val capped = current.takeLast(25)
        _recordedSteps.value = capped
        RecordedTaskStore.saveLatest(applicationContext, capped)
    }

    fun captureReadableTextForExplain(): Pair<String, String> {
        val pkg = _state.value.activePackage.ifBlank { rootInActiveWindow?.packageName?.toString().orEmpty() }
        if (SafetyGuard.isBankingOrPaymentPackage(pkg)) {
            return pkg to "PAUSED_FOR_PAYMENT_SAFETY"
        }
        val nodes = captureScreenTree(maxNodes = 120)
        val joined = nodes.mapNotNull { n -> n.text.trim().takeIf { it.isNotEmpty() } }
            .distinct()
            .joinToString("\n")
        return pkg to ScreenReaderAnalyzer.redactSensitive(joined).take(4000)
    }

    override fun onInterrupt() {
        // No-op; user cancelled or system interrupted.
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        lastNodesMap.clear()
        _state.value = AccessibilitySnapshot(serviceConnected = false)
    }

    private fun extractNodeLabel(node: AccessibilityNodeInfo): String {
        val textPart = node.text?.toString()?.trim().orEmpty()
        if (textPart.isNotEmpty()) return textPart
        val descPart = node.contentDescription?.toString()?.trim().orEmpty()
        if (descPart.isNotEmpty()) return descPart
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val hintPart = node.hintText?.toString()?.trim().orEmpty()
            if (hintPart.isNotEmpty()) return hintPart
        }
        return ""
    }

    fun captureScreenTree(maxNodes: Int = 80): List<ScreenNode> {
        if (_state.value.pausedForSafety) return emptyList()
        val root = rootInActiveWindow ?: return emptyList()
        val pkg = root.packageName?.toString().orEmpty()
        if (SafetyGuard.isBankingOrPaymentPackage(pkg)) {
            _state.value = _state.value.copy(activePackage = pkg, pausedForSafety = true, nodes = emptyList())
            notifySafetyPause(pkg)
            return emptyList()
        }

        val collected = mutableListOf<ScreenNode>()
        lastNodesMap.clear()
        var counter = 1

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null || counter > maxNodes) return
            val rawText = extractNodeLabel(node)
            val clickable = node.isClickable
            val editable = node.isEditable
            val scrollable = node.isScrollable
            val resHint = node.viewIdResourceName?.substringAfterLast('/')?.take(32).orEmpty()
            if (rawText.isNotEmpty() || clickable || editable) {
                val id = "n$counter"
                counter++
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                val role = node.className?.toString()?.substringAfterLast('.') ?: "View"
                collected.add(
                    ScreenNode(
                        id = id,
                        text = rawText.take(120),
                        role = role,
                        clickable = clickable,
                        editable = editable,
                        enabled = node.isEnabled,
                        bounds = bounds,
                        scrollable = scrollable,
                        viewHint = resHint,
                    )
                )
                lastNodesMap[id] = node
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }

        traverse(root)
        _state.value = _state.value.copy(activePackage = pkg, nodes = collected, pausedForSafety = false)
        return collected
    }

    fun formatScreenSummary(): String {
        if (_state.value.pausedForSafety) {
            return "PAUSED_FOR_PAYMENT_SAFETY: Banking or payment app detected (${_state.value.activePackage}). Saarthi does not read or tap inside payment apps."
        }
        val nodes = captureScreenTree()
        if (nodes.isEmpty()) return "No readable UI elements on screen."
        val header = "Package: ${_state.value.activePackage.ifEmpty { "unknown" }}\n"
        return header + nodes.joinToString("\n") { n ->
            val flags = buildList {
                if (n.clickable) add("tap")
                if (n.editable) add("input")
                if (n.scrollable) add("scroll")
                if (!n.enabled) add("disabled")
            }.joinToString(",")
            val idHint = if (n.viewHint.isNotBlank()) " #${n.viewHint}" else ""
            "${n.id} [${n.role}${if (flags.isNotEmpty()) ":$flags" else ""}$idHint] ${n.text}"
        }
    }

    fun tapNodeById(nodeId: String): Boolean {
        if (_state.value.pausedForSafety) return false
        val node = lastNodesMap[nodeId] ?: return false
        val label = extractNodeLabel(node)
        if (SafetyGuard.requiresExplicitPaymentOrDestructiveConfirmation(label)) {
            return false
        }
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        // Walk up one or two parents in case label lives on a child inside a clickable card/row
        var parent = node.parent
        var hops = 0
        while (parent != null && hops < 3) {
            val parentLabel = extractNodeLabel(parent)
            if (SafetyGuard.requiresExplicitPaymentOrDestructiveConfirmation(parentLabel)) {
                return false
            }
            if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            parent = parent.parent
            hops++
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        return tapCoordinates(bounds.exactCenterX(), bounds.exactCenterY())
    }

    fun inputTextIntoNode(nodeId: String, text: String): Boolean {
        if (_state.value.pausedForSafety) return false
        if (SafetyGuard.containsSensitiveCredential(text)) return false
        val node = lastNodesMap[nodeId]
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun clearNodeText(nodeId: String): Boolean {
        if (_state.value.pausedForSafety) return false
        val node = lastNodesMap[nodeId]
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun readFocusedOrEditableText(): String {
        if (_state.value.pausedForSafety) {
            return "PAUSED_FOR_PAYMENT_SAFETY: Cannot read fields inside banking/payment apps."
        }
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null) {
            val txt = focused.text?.toString().orEmpty()
            return if (SafetyGuard.containsSensitiveCredential(txt)) {
                "[Hidden sensitive text field]"
            } else {
                txt.ifBlank { "(Focused text field is empty)" }
            }
        }
        return "No active text input field focused."
    }

    fun tapCoordinates(x: Float, y: Float): Boolean {
        if (_state.value.pausedForSafety) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun performSwipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 350L): Boolean {
        if (_state.value.pausedForSafety) return false
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun longPressNodeById(nodeId: String): Boolean {
        if (_state.value.pausedForSafety) return false
        val node = lastNodesMap[nodeId] ?: return false
        val label = extractNodeLabel(node)
        if (SafetyGuard.requiresExplicitPaymentOrDestructiveConfirmation(label)) return false
        if (node.isLongClickable && node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val path = Path().apply { moveTo(bounds.exactCenterX(), bounds.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 650L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun findAndTapText(query: String): Boolean {
        if (_state.value.pausedForSafety) return false
        val q = query.trim().lowercase()
        if (q.isEmpty()) return false
        if (SafetyGuard.requiresExplicitPaymentOrDestructiveConfirmation(q)) return false
        val nodes = captureScreenTree(maxNodes = 80)
        val match = nodes.firstOrNull { it.text.lowercase() == q }
            ?: nodes.firstOrNull { it.text.lowercase().contains(q) }
            ?: return false
        return tapNodeById(match.id)
    }

    fun scrollScreen(direction: String): Boolean {
        if (_state.value.pausedForSafety) return false
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        return when (direction.lowercase().trim()) {
            "down" -> performSwipe(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.25f)
            "up" -> performSwipe(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.75f)
            "left" -> performSwipe(w * 0.80f, h * 0.5f, w * 0.20f, h * 0.5f)
            "right" -> performSwipe(w * 0.20f, h * 0.5f, w * 0.80f, h * 0.5f)
            else -> performSwipe(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.25f)
        }
    }

    fun submitFocusedAction(): Boolean {
        if (_state.value.pausedForSafety) return false
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                return true
            }
        }
        val nodes = captureScreenTree(maxNodes = 90)
        val candidate = nodes.firstOrNull { n ->
            n.clickable && n.text.lowercase() in setOf("search", "go", "submit", "done", "find")
        } ?: nodes.firstOrNull { n ->
            n.clickable && (n.viewHint.lowercase().contains("search_btn") ||
                n.viewHint.lowercase().contains("search_go") ||
                n.viewHint.lowercase().contains("submit"))
        }
        return candidate != null && tapNodeById(candidate.id)
    }

    fun pressSystemKey(key: String): Boolean = when (key.lowercase().trim()) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "lock_screen" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false
        "screenshot" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) else false
        else -> false
    }

    private fun notifySafetyPause(pkg: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_SAFETY,
                    getString(R.string.notification_channel_safety),
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        val notif = NotificationCompat.Builder(this, CHANNEL_SAFETY)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Tap Pay yourself")
            .setContentText("Saarthi paused screen access for $pkg. We never tap Pay or see your PIN.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIF_SAFETY_ID, notif) }
    }

    companion object {
        private const val CHANNEL_SAFETY = "saarthi_safety"
        private const val NOTIF_SAFETY_ID = 9001

        @Volatile
        var instance: SaarthiAccessibilityService? = null
            private set

        private val _state = MutableStateFlow(AccessibilitySnapshot())
        val state: StateFlow<AccessibilitySnapshot> = _state.asStateFlow()

        private val _isRecording = MutableStateFlow(false)
        val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

        private val _recordedSteps = MutableStateFlow<List<RecordedStep>>(emptyList())
        val recordedSteps: StateFlow<List<RecordedStep>> = _recordedSteps.asStateFlow()

        fun startRecording() {
            _recordedSteps.value = emptyList()
            _isRecording.value = true
        }

        fun stopRecording(): List<RecordedStep> {
            _isRecording.value = false
            return _recordedSteps.value
        }

        fun cancelRecording() {
            _isRecording.value = false
            _recordedSteps.value = emptyList()
        }
    }
}
