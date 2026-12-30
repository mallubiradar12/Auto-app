package com.example.services

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

data class PermissionItemStatus(
    val id: String,
    val title: String,
    val reason: String,
    val granted: Boolean,
    val actionHint: String,
)

object PermissionUtils {

    fun isAccessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val target = ComponentName(context, SaarthiAccessibilityService::class.java).flattenToString()
        return enabled.contains(target, ignoreCase = true)
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        val target = ComponentName(context, SaarthiNotificationListener::class.java).flattenToString()
        return enabled.contains(target, ignoreCase = true)
    }

    fun isOverlayEnabled(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun isNotificationsGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    fun isMicGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun isContactsGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun buildChecklist(context: Context): List<PermissionItemStatus> = listOf(
        PermissionItemStatus(
            id = "accessibility",
            title = "Screen access",
            reason = "Reads and taps. Automatically off in payment apps.",
            granted = isAccessibilityEnabled(context),
            actionHint = "open_accessibility",
        ),
        PermissionItemStatus(
            id = "notifications",
            title = "Notifications",
            reason = "Progress, reminders, and plan updates.",
            granted = isNotificationsGranted(context),
            actionHint = "req_notifications",
        ),
        PermissionItemStatus(
            id = "overlay",
            title = "Show over apps",
            reason = "Keeps the floating Momo icon over any app for quick Mic, Chat, and Hide.",
            granted = isOverlayEnabled(context),
            actionHint = "open_overlay",
        ),
        PermissionItemStatus(
            id = "listener",
            title = "Message access",
            reason = "Reads incoming messages for summaries and auto-reply.",
            granted = isNotificationListenerEnabled(context),
            actionHint = "open_listener",
        ),
        PermissionItemStatus(
            id = "mic",
            title = "Microphone",
            reason = "To hear what you say in English, Hindi, or Hinglish.",
            granted = isMicGranted(context),
            actionHint = "req_mic",
        ),
        PermissionItemStatus(
            id = "contacts",
            title = "Contacts",
            reason = "To look up who to message or auto-reply to.",
            granted = isContactsGranted(context),
            actionHint = "req_contacts",
        ),
        PermissionItemStatus(
            id = "battery",
            title = "Run in background",
            reason = "Keeps reminders and rules running reliably.",
            granted = isIgnoringBatteryOptimizations(context),
            actionHint = "open_battery",
        ),
    )

    fun openSystemSetting(context: Context, actionHint: String) {
        val intent = when (actionHint) {
            "open_accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            "open_overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            "open_listener" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            "open_battery" -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            "open_app_info" -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
