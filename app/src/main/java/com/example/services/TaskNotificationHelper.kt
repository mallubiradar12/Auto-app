package com.example.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process event bus so Pause/Resume and Stop buttons in notifications,
 * the floating bubble, or the live mini-bar synchronize with SaarthiViewModel.
 */
object TaskControlBus {
    private val _stopEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val stopEvents: SharedFlow<Unit> = _stopEvents.asSharedFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    fun requestStop() {
        _isPaused.value = false
        _stopEvents.tryEmit(Unit)
    }

    fun requestPause() {
        _isPaused.value = true
    }

    fun requestResume() {
        _isPaused.value = false
    }

    fun togglePause(): Boolean {
        val next = !_isPaused.value
        _isPaused.value = next
        return next
    }

    fun reset() {
        _isPaused.value = false
    }
}

class TaskControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            TaskNotificationHelper.ACTION_STOP_TASK -> {
                TaskControlBus.requestStop()
                TaskNotificationHelper.clearProgress(context)
                FloatingMomoService.clearTaskStatus(context)
            }
            TaskNotificationHelper.ACTION_PAUSE_TASK -> {
                val nowPaused = TaskControlBus.togglePause()
                FloatingMomoService.setPaused(context, nowPaused)
            }
        }
    }
}

/**
 * Posts start, live-progress (with Pause/Resume and Stop buttons),
 * auto-dismissing finish confirmations, and safe auto-reply preview notifications.
 */
object TaskNotificationHelper {
    const val ACTION_STOP_TASK = "com.example.saarthi.ACTION_STOP_TASK"
    const val ACTION_PAUSE_TASK = "com.example.saarthi.ACTION_PAUSE_TASK"
    const val EXTRA_REVIEW_REPLY_REF = "extra_review_reply_ref"
    const val EXTRA_REVIEW_REPLY_TONE = "extra_review_reply_tone"
    const val EXTRA_DICTATE_REPLY = "extra_dictate_reply"

    private const val CHANNEL_PROGRESS = "saarthi_task_progress"
    private const val NOTIF_PROGRESS_ID = 9201
    private const val NOTIF_RESULT_ID = 9202
    private const val NOTIF_REPLY_PREVIEW_BASE = 9300
    private const val FINISHED_AUTO_DISMISS_MS = 45_000L

    private fun ensureChannels(context: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_PROGRESS,
                    context.getString(R.string.notification_channel_tasks),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Shows live steps while Saarthi performs a task"
                    setShowBadge(false)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    ScheduledTaskReceiver.CHANNEL_TASKS,
                    context.getString(R.string.notification_channel_tasks),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
        }
    }

    private fun openChatPendingIntent(context: Context, reqCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            reqCode,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun stopPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            NOTIF_PROGRESS_ID,
            Intent(context, TaskControlReceiver::class.java).apply {
                action = ACTION_STOP_TASK
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun pausePendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            NOTIF_PROGRESS_ID + 10,
            Intent(context, TaskControlReceiver::class.java).apply {
                action = ACTION_PAUSE_TASK
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun notifyTaskStarted(context: Context, goal: String) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannels(context, nm)
        TaskControlBus.reset()
        val notif = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Task started")
            .setContentText(goal.take(120))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openChatPendingIntent(context, NOTIF_PROGRESS_ID))
            .addAction(android.R.drawable.ic_media_pause, "Pause", pausePendingIntent(context))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPendingIntent(context))
            .build()
        runCatching { nm.notify(NOTIF_PROGRESS_ID, notif) }
    }

    fun notifyTaskStep(context: Context, stepIndex: Int, maxSteps: Int, label: String, paused: Boolean = TaskControlBus.isPaused.value) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannels(context, nm)
        val notif = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(if (paused) "Paused (Step $stepIndex/$maxSteps)" else "Working (Step $stepIndex/$maxSteps)")
            .setContentText(label.take(120))
            .setProgress(maxSteps, stepIndex.coerceAtMost(maxSteps), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openChatPendingIntent(context, NOTIF_PROGRESS_ID))
            .addAction(
                if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (paused) "Resume" else "Pause",
                pausePendingIntent(context),
            )
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPendingIntent(context))
            .build()
        runCatching { nm.notify(NOTIF_PROGRESS_ID, notif) }
    }

    fun notifyTaskFinished(context: Context, title: String, summary: String) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannels(context, nm)
        TaskControlBus.reset()
        runCatching { nm.cancel(NOTIF_PROGRESS_ID) }
        val notif = NotificationCompat.Builder(context, ScheduledTaskReceiver.CHANNEL_TASKS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title.take(80))
            .setContentText(summary.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary.take(400)))
            .setAutoCancel(true)
            .setTimeoutAfter(FINISHED_AUTO_DISMISS_MS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openChatPendingIntent(context, NOTIF_RESULT_ID))
            .build()
        runCatching { nm.notify(NOTIF_RESULT_ID, notif) }
    }

    fun notifyAutoReplyPreview(
        context: Context,
        shortRef: String,
        appName: String,
        sender: String,
        messagePreview: String,
        tone: String,
        withVoiceDictate: Boolean = false,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannels(context, nm)
        val notifId = NOTIF_REPLY_PREVIEW_BASE + (shortRef.hashCode() and 0xFF)
        val reviewIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_REVIEW_REPLY_REF, shortRef)
                putExtra(EXTRA_REVIEW_REPLY_TONE, tone)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, ScheduledTaskReceiver.CHANNEL_TASKS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Reply ready • $appName ($sender)")
            .setContentText("Tap to preview & confirm reply to: ${messagePreview.take(90)}")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Message from $sender:\n\"${messagePreview.take(180)}\"\n\nTap to draft a $tone reply and confirm before sending.")
            )
            .setAutoCancel(true)
            .setTimeoutAfter(120_000L)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(reviewIntent)
            .addAction(android.R.drawable.ic_menu_send, "Review & Reply", reviewIntent)

        if (withVoiceDictate) {
            val dictateIntent = PendingIntent.getActivity(
                context,
                notifId + 500,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_REVIEW_REPLY_REF, shortRef)
                    putExtra(EXTRA_REVIEW_REPLY_TONE, tone)
                    putExtra(EXTRA_DICTATE_REPLY, true)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(android.R.drawable.ic_btn_speak_now, "Dictate Reply", dictateIntent)
        }
        runCatching { nm.notify(notifId, builder.build()) }
    }

    fun clearProgress(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.cancel(NOTIF_PROGRESS_ID) }
    }
}
