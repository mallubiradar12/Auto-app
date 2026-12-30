package com.example.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.RoutineStore
import com.example.data.local.SmartTriggerRecord
import com.example.data.local.SmartTriggerStore
import com.example.data.local.SmartTriggerType
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class SmartTriggerEvent(
    val trigger: SmartTriggerRecord,
    val sourceLabel: String,
)

object SmartTriggerBus {
    private val _events = MutableSharedFlow<SmartTriggerEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<SmartTriggerEvent> = _events.asSharedFlow()

    fun emit(event: SmartTriggerEvent) {
        _events.tryEmit(event)
    }
}

/**
 * Evaluates Charging and Bluetooth connection events against saved Smart Triggers.
 */
class SmartTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val (type, label) = when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> SmartTriggerType.CHARGING_CONNECTED to "Charger connected"
            Intent.ACTION_POWER_DISCONNECTED -> SmartTriggerType.CHARGING_DISCONNECTED to "Charger unplugged"
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val deviceName = if (
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                ) {
                    val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    runCatching { device?.name }.getOrNull().orEmpty()
                } else {
                    ""
                }
                SmartTriggerType.BLUETOOTH_CONNECTED to deviceName.ifBlank { "Bluetooth device" }
            }
            else -> return
        }
        SmartTriggerMonitor.dispatchEvent(context, type, label)
    }
}

/**
 * Monitors Wi-Fi connect/disconnect via ConnectivityManager (zero location permission required)
 * and dispatches matching Smart Triggers with cooldown enforcement.
 */
object SmartTriggerMonitor {
    private const val CHANNEL_TRIGGERS = "saarthi_triggers"
    private const val NOTIF_TRIGGER_BASE = 9400
    const val EXTRA_RUN_ROUTINE_ID = "extra_run_routine_id"

    private var registered = false
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun registerWifiMonitor(context: Context) {
        if (registered) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                dispatchEvent(context.applicationContext, SmartTriggerType.WIFI_CONNECTED, "Wi-Fi")
            }

            override fun onLost(network: Network) {
                dispatchEvent(context.applicationContext, SmartTriggerType.WIFI_DISCONNECTED, "Wi-Fi")
            }
        }
        runCatching {
            cm.registerNetworkCallback(request, cb)
            callback = cb
            registered = true
        }
    }

    fun unregisterWifiMonitor(context: Context) {
        val cb = callback ?: return
        val cm = context.getSystemService(ConnectivityManager::class.java)
        runCatching { cm?.unregisterNetworkCallback(cb) }
        callback = null
        registered = false
    }

    fun dispatchEvent(context: Context, type: SmartTriggerType, sourceLabel: String) {
        val now = System.currentTimeMillis()
        val triggers = SmartTriggerStore.loadAll(context)
        val matched = SmartTriggerStore.findMatchingTriggers(triggers, type, sourceLabel, now)
        if (matched.isEmpty()) return

        SmartTriggerStore.markFired(context, matched.map { it.id }.toSet(), now)
        matched.forEach { trigger ->
            SmartTriggerBus.emit(SmartTriggerEvent(trigger, sourceLabel))
            postTriggerNotification(context, trigger, sourceLabel)
        }
    }

    private fun postTriggerNotification(context: Context, trigger: SmartTriggerRecord, sourceLabel: String) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_TRIGGERS,
                    "Smart triggers",
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
        }
        val routines = RoutineStore.loadAll(context)
        val routineName = routines.firstOrNull { it.id == trigger.targetRoutineId }?.name
        val body = when {
            !routineName.isNullOrBlank() -> "Tap to run routine: $routineName"
            trigger.targetInstruction.isNotBlank() -> trigger.targetInstruction
            else -> "Triggered by $sourceLabel"
        }
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (trigger.targetRoutineId.isNotBlank()) {
                putExtra(EXTRA_RUN_ROUTINE_ID, trigger.targetRoutineId)
            } else if (trigger.targetInstruction.isNotBlank()) {
                putExtra(ScheduledTaskReceiver.EXTRA_RUN_INSTRUCTION, trigger.targetInstruction)
            }
        }
        val notifId = NOTIF_TRIGGER_BASE + (trigger.id.hashCode() and 0xFF)
        val pi = PendingIntent.getActivity(
            context,
            notifId,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_TRIGGERS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("${trigger.name} • $sourceLabel")
            .setContentText(body)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000L)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(notifId, notif) }
    }
}
