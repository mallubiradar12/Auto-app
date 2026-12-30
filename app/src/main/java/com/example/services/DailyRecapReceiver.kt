package com.example.services

import android.app.AlarmManager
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
import com.example.data.local.DailyActivityStore
import com.example.data.prefs.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

object DailyRecapScheduler {
    private const val REQUEST_CODE = 9601
    const val EXTRA_OPEN_RECAP = "extra_open_daily_recap"

    fun nextTriggerMillis(hour: Int, minute: Int, nowMillis: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis + 5_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }

    fun schedule(context: Context, hour: Int = 21, minute: Int = 0) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, DailyRecapReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching {
            am.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextTriggerMillis(hour, minute),
                pi,
            )
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, DailyRecapReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        am.cancel(pi)
    }
}

class DailyRecapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = AppPreferences(context.applicationContext).stateFlow.first()
                val isPreview = intent.getBooleanExtra(EXTRA_IS_PREVIEW, false)
                if (!prefs.dailyRecapEnabled && !isPreview) return@launch

                val today = DailyActivityStore.getToday(context.applicationContext)
                val summary = today.summarySentence()

                val nm = context.getSystemService(NotificationManager::class.java)
                if (nm != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        nm.createNotificationChannel(
                            NotificationChannel(
                                CHANNEL_RECAP,
                                "Daily Activity Recap",
                                NotificationManager.IMPORTANCE_DEFAULT,
                            )
                        )
                    }
                    val openPi = PendingIntent.getActivity(
                        context,
                        9602,
                        Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            putExtra(DailyRecapScheduler.EXTRA_OPEN_RECAP, true)
                        },
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    val notif = NotificationCompat.Builder(context, CHANNEL_RECAP)
                        .setSmallIcon(R.mipmap.ic_launcher)
                        .setContentTitle("Your Daily Recap with Momo")
                        .setContentText(summary)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                        .setAutoCancel(true)
                        .setContentIntent(openPi)
                        .build()
                    runCatching { nm.notify(NOTIF_RECAP_ID, notif) }
                }
                if (prefs.dailyRecapEnabled) {
                    DailyRecapScheduler.schedule(context.applicationContext, prefs.dailyRecapHour, prefs.dailyRecapMinute)
                }
                SaarthiWidgetProvider.updateAllWidgets(context.applicationContext)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val CHANNEL_RECAP = "saarthi_daily_recap"
        private const val NOTIF_RECAP_ID = 9600
        const val EXTRA_IS_PREVIEW = "extra_is_preview"
    }
}
