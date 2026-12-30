package com.example.services

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.local.DailyActivityStore
import com.example.data.prefs.AppPreferences
import com.example.ui.theme.MomoAccentTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 4x2 Home Screen Widget showing glossy 3D Momo, current mood, next scheduled task,
 * today's completed count, and 4 one-tap quick actions (Mic, Chat, Explain, Routines).
 */
class SaarthiWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { widgetId ->
            val views = buildRemoteViews(context)
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    companion object {
        const val EXTRA_OPEN_ROUTINES = "extra_open_routines"

        fun updateAllWidgets(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, SaarthiWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isNotEmpty()) {
                    val views = buildRemoteViews(context)
                    ids.forEach { manager.updateAppWidget(it, views) }
                }
            }
        }

        private fun buildRemoteViews(context: Context): RemoteViews {
            val prefs = runCatching {
                runBlocking { AppPreferences(context.applicationContext).stateFlow.first() }
            }.getOrNull()
            val mood = prefs?.lastMoodLabel?.ifBlank { "Ready" } ?: "Ready"
            val accent = MomoAccentTheme.fromId(prefs?.momoAccentTheme)
            val today = DailyActivityStore.getToday(context)
            val nextAlarm = LocalAlarmStore.getNextUpcoming(context)

            val nextText = if (nextAlarm != null) {
                val timeStr = SimpleDateFormat("h:mm a", Locale.US).format(Date(nextAlarm.triggerAtMillis))
                "Next: ${nextAlarm.instruction.take(28)} ($timeStr)"
            } else {
                "No upcoming tasks • ${today.totalActions} done today"
            }

            val views = RemoteViews(context.packageName, R.layout.widget_saarthi_momo)
            views.setTextViewText(R.id.widget_mood_badge, "Momo • $mood (${accent.displayName})")
            views.setTextViewText(R.id.widget_next_task, nextText)
            views.setTextViewText(R.id.widget_today_count, "${today.totalActions} today")

            views.setOnClickPendingIntent(
                R.id.widget_root,
                actionIntent(context, 7001, Intent(context, MainActivity::class.java)),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_mic,
                actionIntent(
                    context,
                    7002,
                    Intent(context, MainActivity::class.java).apply {
                        putExtra(FloatingMomoService.EXTRA_START_VOICE, true)
                    },
                ),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_chat,
                actionIntent(context, 7003, Intent(context, MainActivity::class.java)),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_explain,
                actionIntent(
                    context,
                    7004,
                    Intent(context, MainActivity::class.java).apply {
                        putExtra(FloatingMomoService.EXTRA_EXPLAIN_SCREEN, true)
                    },
                ),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_routines,
                actionIntent(
                    context,
                    7005,
                    Intent(context, MainActivity::class.java).apply {
                        putExtra(EXTRA_OPEN_ROUTINES, true)
                    },
                ),
            )
            return views
        }

        private fun actionIntent(context: Context, reqCode: Int, base: Intent): PendingIntent {
            base.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            return PendingIntent.getActivity(
                context,
                reqCode,
                base,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
