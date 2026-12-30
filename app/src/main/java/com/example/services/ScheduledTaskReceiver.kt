package com.example.services

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.DailyActivityStore
import com.example.data.prefs.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class SavedAlarmRecord(
    val taskId: String,
    val instruction: String,
    val triggerAtMillis: Long,
    val repeatRule: String = "once", // "once" | "hourly" | "daily" | "weekly" | "weekdays"
    val intervalHours: Int = 0,
)

/**
 * Lightweight local store so scheduled & recurring alarms survive device restarts
 * even before Firestore syncs online.
 */
object LocalAlarmStore {
    private const val PREFS_NAME = "saarthi_scheduled_alarms"
    private const val KEY_ALARMS = "alarms_json"

    fun save(context: Context, record: SavedAlarmRecord) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val list = loadAll(context).filterNot { it.taskId == record.taskId } + record
        prefs.edit().putString(KEY_ALARMS, encode(list)).apply()
    }

    fun remove(context: Context, taskId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val list = loadAll(context).filterNot { it.taskId == taskId }
        prefs.edit().putString(KEY_ALARMS, encode(list)).apply()
    }

    fun loadAll(context: Context): List<SavedAlarmRecord> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ALARMS, null) ?: return emptyList()
        return decode(raw)
    }

    fun getNextUpcoming(context: Context, nowMillis: Long = System.currentTimeMillis()): SavedAlarmRecord? =
        loadAll(context)
            .filter { it.triggerAtMillis > nowMillis }
            .minByOrNull { it.triggerAtMillis }

    fun encode(records: List<SavedAlarmRecord>): String {
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.taskId)
                    put("instruction", r.instruction)
                    put("triggerAt", r.triggerAtMillis)
                    put("repeatRule", r.repeatRule)
                    put("intervalHours", r.intervalHours)
                }
            )
        }
        return arr.toString()
    }

    fun decode(raw: String): List<SavedAlarmRecord> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val instr = obj.optString("instruction")
                val trigger = obj.optLong("triggerAt", 0L)
                val rule = obj.optString("repeatRule", "once").ifBlank { "once" }
                val interval = obj.optInt("intervalHours", 0)
                if (id.isNotBlank() && trigger > 0L) {
                    add(SavedAlarmRecord(id, instr.ifBlank { "Scheduled task" }, trigger, rule, interval))
                }
            }
        }
    }
}

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(ScheduledTaskReceiver.EXTRA_TASK_ID) ?: return
        val instruction = intent.getStringExtra(ScheduledTaskReceiver.EXTRA_INSTRUCTION) ?: "Reminder"
        val repeatRule = intent.getStringExtra(ScheduledTaskReceiver.EXTRA_REPEAT_RULE) ?: "once"
        val intervalHours = intent.getIntExtra(ScheduledTaskReceiver.EXTRA_INTERVAL_HOURS, 0)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(taskId.hashCode())

        when (intent.action) {
            ACTION_SNOOZE -> {
                val snoozeAt = System.currentTimeMillis() + 15 * 60_000L
                ScheduledTaskReceiver.schedule(
                    context = context,
                    taskId = taskId,
                    instruction = instruction,
                    triggerAtMillis = snoozeAt,
                    repeatRule = repeatRule,
                    intervalHours = intervalHours,
                )
                SaarthiWidgetProvider.updateAllWidgets(context)
            }
            ACTION_MARK_DONE -> {
                DailyActivityStore.record(context, "reminder", highlight = "Done: ${instruction.take(45)}")
                if (repeatRule == "once") {
                    LocalAlarmStore.remove(context, taskId)
                }
                SaarthiWidgetProvider.updateAllWidgets(context)
            }
        }
    }

    companion object {
        const val ACTION_SNOOZE = "com.example.reminder.ACTION_SNOOZE"
        const val ACTION_MARK_DONE = "com.example.reminder.ACTION_MARK_DONE"
    }
}

class ScheduledTaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return
        val instruction = intent.getStringExtra(EXTRA_INSTRUCTION) ?: "Scheduled task"
        val repeatRule = intent.getStringExtra(EXTRA_REPEAT_RULE) ?: "once"
        val intervalHours = intent.getIntExtra(EXTRA_INTERVAL_HOURS, 0)
        val triggerAt = intent.getLongExtra(EXTRA_TRIGGER_AT, System.currentTimeMillis())

        // Schedule next occurrence if recurring, otherwise clear from local store
        val nextMillis = SmartReminderParser.computeNextOccurrence(
            repeatRule = repeatRule,
            intervalHours = intervalHours,
            previousTriggerMillis = triggerAt,
        )
        if (nextMillis != null) {
            schedule(context, taskId, instruction, nextMillis, repeatRule, intervalHours)
        } else {
            LocalAlarmStore.remove(context, taskId)
        }

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_TASKS,
                    context.getString(R.string.notification_channel_tasks),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
        }

        val openIntent = PendingIntent.getActivity(
            context,
            taskId.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_RUN_INSTRUCTION, instruction)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val snoozeIntent = PendingIntent.getBroadcast(
            context,
            taskId.hashCode() + 101,
            Intent(context, ReminderActionReceiver::class.java).apply {
                action = ReminderActionReceiver.ACTION_SNOOZE
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_INSTRUCTION, instruction)
                putExtra(EXTRA_REPEAT_RULE, repeatRule)
                putExtra(EXTRA_INTERVAL_HOURS, intervalHours)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val doneIntent = PendingIntent.getBroadcast(
            context,
            taskId.hashCode() + 202,
            Intent(context, ReminderActionReceiver::class.java).apply {
                action = ReminderActionReceiver.ACTION_MARK_DONE
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_INSTRUCTION, instruction)
                putExtra(EXTRA_REPEAT_RULE, repeatRule)
                putExtra(EXTRA_INTERVAL_HOURS, intervalHours)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val title = if (repeatRule != "once") "Saarthi reminder ($repeatRule)" else "Saarthi reminder"
        val notif = NotificationCompat.Builder(context, CHANNEL_TASKS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(instruction)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_recent_history, "Snooze 15m", snoozeIntent)
            .addAction(android.R.drawable.checkbox_on_background, "Mark Done", doneIntent)
            .setAutoCancel(true)
            .build()

        runCatching { nm.notify(taskId.hashCode(), notif) }
        SaarthiWidgetProvider.updateAllWidgets(context)
    }

    companion object {
        const val CHANNEL_TASKS = "saarthi_tasks"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_INSTRUCTION = "instruction"
        const val EXTRA_REPEAT_RULE = "repeat_rule"
        const val EXTRA_INTERVAL_HOURS = "interval_hours"
        const val EXTRA_TRIGGER_AT = "trigger_at"
        const val EXTRA_RUN_INSTRUCTION = "run_instruction"

        fun schedule(
            context: Context,
            taskId: String,
            instruction: String,
            triggerAtMillis: Long,
            repeatRule: String = "once",
            intervalHours: Int = 0,
        ) {
            if (triggerAtMillis <= System.currentTimeMillis()) return
            LocalAlarmStore.save(
                context,
                SavedAlarmRecord(taskId, instruction, triggerAtMillis, repeatRule, intervalHours),
            )
            scheduleAlarmOnly(context, taskId, instruction, triggerAtMillis, repeatRule, intervalHours)
            SaarthiWidgetProvider.updateAllWidgets(context)
        }

        fun scheduleAlarmOnly(
            context: Context,
            taskId: String,
            instruction: String,
            triggerAtMillis: Long,
            repeatRule: String = "once",
            intervalHours: Int = 0,
        ) {
            if (triggerAtMillis <= System.currentTimeMillis()) return
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val intent = Intent(context, ScheduledTaskReceiver::class.java).apply {
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_INSTRUCTION, instruction)
                putExtra(EXTRA_REPEAT_RULE, repeatRule)
                putExtra(EXTRA_INTERVAL_HOURS, intervalHours)
                putExtra(EXTRA_TRIGGER_AT, triggerAtMillis)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                taskId.hashCode(),
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        }

        fun cancel(context: Context, taskId: String) {
            LocalAlarmStore.remove(context, taskId)
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val intent = Intent(context, ScheduledTaskReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context,
                taskId.hashCode(),
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            ) ?: return
            am.cancel(pi)
            SaarthiWidgetProvider.updateAllWidgets(context)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    ScheduledTaskReceiver.CHANNEL_TASKS,
                    context.getString(R.string.notification_channel_tasks),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
        }

        // Re-schedule all saved future & recurring alarms immediately
        val now = System.currentTimeMillis()
        LocalAlarmStore.loadAll(context).forEach { record ->
            if (record.triggerAtMillis > now) {
                ScheduledTaskReceiver.scheduleAlarmOnly(
                    context,
                    record.taskId,
                    record.instruction,
                    record.triggerAtMillis,
                    record.repeatRule,
                    record.intervalHours,
                )
            } else {
                val next = SmartReminderParser.computeNextOccurrence(
                    record.repeatRule,
                    record.intervalHours,
                    record.triggerAtMillis,
                    now,
                )
                if (next != null) {
                    ScheduledTaskReceiver.schedule(context, record.taskId, record.instruction, next, record.repeatRule, record.intervalHours)
                } else {
                    LocalAlarmStore.remove(context, record.taskId)
                }
            }
        }

        // Restore floating Momo bubble, daily recap alarm & widget after reboot
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = AppPreferences(context.applicationContext).stateFlow.first()
                if (prefs.floatingMomoEnabled && Settings.canDrawOverlays(context)) {
                    FloatingMomoService.showPersistent(context.applicationContext)
                }
                if (prefs.dailyRecapEnabled) {
                    DailyRecapScheduler.schedule(context.applicationContext, prefs.dailyRecapHour, prefs.dailyRecapMinute)
                }
                SaarthiWidgetProvider.updateAllWidgets(context.applicationContext)
            } catch (_: Exception) {
                // Android 12+ may restrict starting some foreground services from boot
            } finally {
                pendingResult.finish()
            }
        }
    }
}
