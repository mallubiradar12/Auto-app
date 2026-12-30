package com.example.data.local

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

// ─── 1. One-Tap Routines ────────────────────────────────────────────────────

data class RoutineStep(
    val id: String = UUID.randomUUID().toString(),
    val type: String, // "instruction" | "open_app" | "open_settings" | "volume" | "read_notifications" | "unread_emails" | "speak" | "delay"
    val label: String,
    val payload: String,
)

data class RoutineRecord(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val iconTag: String = "sparkle", // "morning" | "work" | "sleep" | "sparkle"
    val description: String = "",
    val steps: List<RoutineStep> = emptyList(),
    val isPreset: Boolean = false,
    val lastRunMillis: Long = 0L,
    val runCount: Int = 0,
)

object RoutineStore {
    private const val PREFS = "saarthi_routines"
    private const val KEY = "routines_json"

    fun loadAll(context: Context): List<RoutineRecord> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultPresets()
            saveAll(context, defaults)
            return defaults
        }
        return decode(raw).ifEmpty { defaultPresets() }
    }

    fun saveAll(context: Context, routines: List<RoutineRecord>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY, encode(routines)).apply()
    }

    fun upsert(context: Context, routine: RoutineRecord): List<RoutineRecord> {
        val updated = loadAll(context).filterNot { it.id == routine.id } + routine
        saveAll(context, updated)
        return updated
    }

    fun delete(context: Context, id: String): List<RoutineRecord> {
        val updated = loadAll(context).filterNot { it.id == id }
        saveAll(context, updated)
        return updated
    }

    fun markRun(context: Context, id: String, nowMillis: Long = System.currentTimeMillis()): List<RoutineRecord> {
        val updated = loadAll(context).map {
            if (it.id == id) it.copy(lastRunMillis = nowMillis, runCount = it.runCount + 1) else it
        }
        saveAll(context, updated)
        return updated
    }

    fun defaultPresets(): List<RoutineRecord> = listOf(
        RoutineRecord(
            id = "preset_morning",
            name = "Morning",
            iconTag = "morning",
            description = "Notifications, unread emails, battery & daily greeting",
            isPreset = true,
            steps = listOf(
                RoutineStep("m1", "speak", "Greet good morning", "Good morning! Here is your daily catch-up."),
                RoutineStep("m2", "read_notifications", "Read notifications", "all"),
                RoutineStep("m3", "unread_emails", "Check unread emails", "email"),
                RoutineStep("m4", "instruction", "Check battery & status", "Check my battery and device info"),
            ),
        ),
        RoutineRecord(
            id = "preset_work",
            name = "Work",
            iconTag = "work",
            description = "Mute notifications, check emails & summarize messages",
            isPreset = true,
            steps = listOf(
                RoutineStep("w1", "volume", "Mute notification volume", "notification:mute"),
                RoutineStep("w2", "unread_emails", "Check unread emails", "email"),
                RoutineStep("w3", "instruction", "Review pending tasks", "List my scheduled tasks"),
            ),
        ),
        RoutineRecord(
            id = "preset_sleep",
            name = "Sleep",
            iconTag = "sleep",
            description = "Mute ringtone, turn off flashlight & open alarm clock",
            isPreset = true,
            steps = listOf(
                RoutineStep("s1", "volume", "Mute ringtone", "ring:mute"),
                RoutineStep("s2", "instruction", "Turn off flashlight", "Turn off flashlight"),
                RoutineStep("s3", "speak", "Good night message", "Good night! Sleep well, I'll watch your reminders."),
            ),
        ),
    )

    fun encode(items: List<RoutineRecord>): String = JSONArray().apply {
        items.forEach { r ->
            put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("iconTag", r.iconTag)
                    put("description", r.description)
                    put("isPreset", r.isPreset)
                    put("lastRunMillis", r.lastRunMillis)
                    put("runCount", r.runCount)
                    put(
                        "steps",
                        JSONArray().apply {
                            r.steps.forEach { s ->
                                put(
                                    JSONObject().apply {
                                        put("id", s.id)
                                        put("type", s.type)
                                        put("label", s.label)
                                        put("payload", s.payload)
                                    }
                                )
                            }
                        }
                    )
                }
            )
        }
    }.toString()

    fun decode(raw: String): List<RoutineRecord> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { continue }
                val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
                val steps = buildList {
                    for (j in 0 until stepsArr.length()) {
                        val sObj = stepsArr.optJSONObject(j) ?: continue
                        val type = sObj.optString("type").ifBlank { "instruction" }
                        val label = sObj.optString("label").ifBlank { type }
                        val payload = sObj.optString("payload")
                        add(RoutineStep(sObj.optString("id").ifBlank { UUID.randomUUID().toString() }, type, label, payload))
                    }
                }
                add(
                    RoutineRecord(
                        id = id,
                        name = obj.optString("name").ifBlank { "Routine" },
                        iconTag = obj.optString("iconTag").ifBlank { "sparkle" },
                        description = obj.optString("description"),
                        steps = steps,
                        isPreset = obj.optBoolean("isPreset", false),
                        lastRunMillis = obj.optLong("lastRunMillis", 0L),
                        runCount = obj.optInt("runCount", 0),
                    )
                )
            }
        }
    }
}

// ─── 2. Smart Charging / Wi-Fi / Bluetooth Triggers ─────────────────────────

enum class SmartTriggerType(val id: String, val label: String) {
    CHARGING_CONNECTED("charging_connected", "Charger plugged in"),
    CHARGING_DISCONNECTED("charging_disconnected", "Charger unplugged"),
    WIFI_CONNECTED("wifi_connected", "Wi-Fi connected"),
    WIFI_DISCONNECTED("wifi_disconnected", "Wi-Fi disconnected"),
    BLUETOOTH_CONNECTED("bluetooth_connected", "Bluetooth device connected");

    companion object {
        fun fromId(raw: String): SmartTriggerType =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: CHARGING_CONNECTED
    }
}

data class SmartTriggerRecord(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: SmartTriggerType,
    val filterLabel: String = "", // optional Wi-Fi/BT device name
    val targetRoutineId: String = "",
    val targetInstruction: String = "",
    val cooldownMinutes: Int = 15,
    val enabled: Boolean = true,
    val lastFiredMillis: Long = 0L,
    val fireCount: Int = 0,
)

object SmartTriggerStore {
    private const val PREFS = "saarthi_smart_triggers"
    private const val KEY = "triggers_json"

    fun loadAll(context: Context): List<SmartTriggerRecord> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return decode(raw)
    }

    fun saveAll(context: Context, items: List<SmartTriggerRecord>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY, encode(items)).apply()
    }

    fun upsert(context: Context, item: SmartTriggerRecord): List<SmartTriggerRecord> {
        val updated = loadAll(context).filterNot { it.id == item.id } + item
        saveAll(context, updated)
        return updated
    }

    fun delete(context: Context, id: String): List<SmartTriggerRecord> {
        val updated = loadAll(context).filterNot { it.id == id }
        saveAll(context, updated)
        return updated
    }

    fun toggle(context: Context, id: String, enabled: Boolean): List<SmartTriggerRecord> {
        val updated = loadAll(context).map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveAll(context, updated)
        return updated
    }

    fun findMatchingTriggers(
        triggers: List<SmartTriggerRecord>,
        eventType: SmartTriggerType,
        deviceOrNetworkName: String,
        nowMillis: Long,
    ): List<SmartTriggerRecord> {
        val cleanName = deviceOrNetworkName.trim().lowercase()
        return triggers.filter { t ->
            if (!t.enabled || t.type != eventType) return@filter false
            val cooldownMs = t.cooldownMinutes.coerceAtLeast(1) * 60_000L
            if (t.lastFiredMillis > 0L && nowMillis - t.lastFiredMillis < cooldownMs) return@filter false
            val filter = t.filterLabel.trim().lowercase()
            filter.isEmpty() || (cleanName.isNotEmpty() && cleanName.contains(filter))
        }
    }

    fun markFired(context: Context, ids: Set<String>, nowMillis: Long = System.currentTimeMillis()) {
        val updated = loadAll(context).map {
            if (it.id in ids) it.copy(lastFiredMillis = nowMillis, fireCount = it.fireCount + 1) else it
        }
        saveAll(context, updated)
    }

    fun encode(items: List<SmartTriggerRecord>): String = JSONArray().apply {
        items.forEach { t ->
            put(
                JSONObject().apply {
                    put("id", t.id)
                    put("name", t.name)
                    put("type", t.type.id)
                    put("filterLabel", t.filterLabel)
                    put("targetRoutineId", t.targetRoutineId)
                    put("targetInstruction", t.targetInstruction)
                    put("cooldownMinutes", t.cooldownMinutes)
                    put("enabled", t.enabled)
                    put("lastFiredMillis", t.lastFiredMillis)
                    put("fireCount", t.fireCount)
                }
            )
        }
    }.toString()

    fun decode(raw: String): List<SmartTriggerRecord> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { continue }
                add(
                    SmartTriggerRecord(
                        id = id,
                        name = obj.optString("name").ifBlank { "Smart trigger" },
                        type = SmartTriggerType.fromId(obj.optString("type")),
                        filterLabel = obj.optString("filterLabel"),
                        targetRoutineId = obj.optString("targetRoutineId"),
                        targetInstruction = obj.optString("targetInstruction"),
                        cooldownMinutes = obj.optInt("cooldownMinutes", 15).coerceAtLeast(1),
                        enabled = obj.optBoolean("enabled", true),
                        lastFiredMillis = obj.optLong("lastFiredMillis", 0L),
                        fireCount = obj.optInt("fireCount", 0),
                    )
                )
            }
        }
    }
}

// ─── 3. Daily Activity Recap Log ────────────────────────────────────────────

data class DailyActivitySnapshot(
    val dateKey: String,
    val tasksCompleted: Int = 0,
    val routinesRun: Int = 0,
    val remindersDone: Int = 0,
    val notificationsRead: Int = 0,
    val screenExplains: Int = 0,
    val highlights: List<String> = emptyList(),
) {
    val totalActions: Int
        get() = tasksCompleted + routinesRun + remindersDone + notificationsRead + screenExplains

    fun summarySentence(): String {
        if (totalActions == 0) return "No completed actions yet today — tap Momo whenever you need a hand!"
        val parts = buildList {
            if (tasksCompleted > 0) add("$tasksCompleted task${if (tasksCompleted == 1) "" else "s"}")
            if (routinesRun > 0) add("$routinesRun routine${if (routinesRun == 1) "" else "s"}")
            if (remindersDone > 0) add("$remindersDone reminder${if (remindersDone == 1) "" else "s"}")
            if (screenExplains > 0) add("$screenExplains screen summary")
            if (notificationsRead > 0) add("$notificationsRead message check${if (notificationsRead == 1) "" else "s"}")
        }
        return "Today you completed ${parts.joinToString(", ")}."
    }
}

object DailyActivityStore {
    private const val PREFS = "saarthi_daily_activity"
    private const val KEY = "days_json"
    private const val MAX_DAYS = 14

    fun todayKey(nowMillis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))

    fun loadHistory(context: Context): List<DailyActivitySnapshot> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return decode(raw)
    }

    fun getToday(context: Context, nowMillis: Long = System.currentTimeMillis()): DailyActivitySnapshot {
        val key = todayKey(nowMillis)
        return loadHistory(context).firstOrNull { it.dateKey == key } ?: DailyActivitySnapshot(dateKey = key)
    }

    fun record(
        context: Context,
        kind: String, // "task" | "routine" | "reminder" | "notification" | "explain"
        highlight: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
    ): DailyActivitySnapshot {
        val key = todayKey(nowMillis)
        val history = loadHistory(context).toMutableList()
        val idx = history.indexOfFirst { it.dateKey == key }
        val cur = if (idx >= 0) history.removeAt(idx) else DailyActivitySnapshot(dateKey = key)
        val newHighlights = if (!highlight.isNullOrBlank()) {
            (listOf(highlight.take(80)) + cur.highlights).distinct().take(12)
        } else cur.highlights
        val updated = when (kind) {
            "task" -> cur.copy(tasksCompleted = cur.tasksCompleted + 1, highlights = newHighlights)
            "routine" -> cur.copy(routinesRun = cur.routinesRun + 1, highlights = newHighlights)
            "reminder" -> cur.copy(remindersDone = cur.remindersDone + 1, highlights = newHighlights)
            "notification" -> cur.copy(notificationsRead = cur.notificationsRead + 1, highlights = newHighlights)
            "explain" -> cur.copy(screenExplains = cur.screenExplains + 1, highlights = newHighlights)
            else -> cur.copy(highlights = newHighlights)
        }
        history.add(0, updated)
        val trimmed = history.sortedByDescending { it.dateKey }.take(MAX_DAYS)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, encode(trimmed)).apply()
        return updated
    }

    fun encode(items: List<DailyActivitySnapshot>): String = JSONArray().apply {
        items.forEach { d ->
            put(
                JSONObject().apply {
                    put("dateKey", d.dateKey)
                    put("tasksCompleted", d.tasksCompleted)
                    put("routinesRun", d.routinesRun)
                    put("remindersDone", d.remindersDone)
                    put("notificationsRead", d.notificationsRead)
                    put("screenExplains", d.screenExplains)
                    put("highlights", JSONArray().apply { d.highlights.forEach { put(it) } })
                }
            )
        }
    }.toString()

    fun decode(raw: String): List<DailyActivitySnapshot> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val dateKey = obj.optString("dateKey").ifBlank { continue }
                val hlArr = obj.optJSONArray("highlights") ?: JSONArray()
                val hls = (0 until hlArr.length()).mapNotNull { hlArr.optString(it).takeIf(String::isNotBlank) }
                add(
                    DailyActivitySnapshot(
                        dateKey = dateKey,
                        tasksCompleted = obj.optInt("tasksCompleted", 0),
                        routinesRun = obj.optInt("routinesRun", 0),
                        remindersDone = obj.optInt("remindersDone", 0),
                        notificationsRead = obj.optInt("notificationsRead", 0),
                        screenExplains = obj.optInt("screenExplains", 0),
                        highlights = hls,
                    )
                )
            }
        }
    }
}

// ─── 4. Visual Task Recorder Steps ──────────────────────────────────────────

data class RecordedStep(
    val action: String, // "tap" | "input" | "scroll" | "open_app"
    val targetLabel: String,
    val appPackage: String,
    val textValue: String = "",
    val timestampMillis: Long = System.currentTimeMillis(),
) {
    fun toHumanStep(): String = when (action) {
        "open_app" -> "Open ${targetLabel.ifBlank { appPackage }}"
        "input" -> "Type into \"$targetLabel\""
        "scroll" -> "Scroll $targetLabel"
        else -> "Tap \"$targetLabel\""
    }
}

object RecordedTaskStore {
    private const val PREFS = "saarthi_recorded_tasks"
    private const val KEY = "last_steps"

    fun saveLatest(context: Context, steps: List<RecordedStep>) {
        val arr = JSONArray().apply {
            steps.forEach { s ->
                put(
                    JSONObject().apply {
                        put("action", s.action)
                        put("targetLabel", s.targetLabel)
                        put("appPackage", s.appPackage)
                        put("textValue", s.textValue)
                        put("timestampMillis", s.timestampMillis)
                    }
                )
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun loadLatest(context: Context): List<RecordedStep> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    RecordedStep(
                        action = obj.optString("action", "tap"),
                        targetLabel = obj.optString("targetLabel"),
                        appPackage = obj.optString("appPackage"),
                        textValue = obj.optString("textValue"),
                        timestampMillis = obj.optLong("timestampMillis", 0L),
                    )
                )
            }
        }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
