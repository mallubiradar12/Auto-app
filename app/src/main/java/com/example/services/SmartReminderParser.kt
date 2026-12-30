package com.example.services

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class ParsedSmartReminder(
    val instruction: String,
    val triggerAtMillis: Long,
    val repeatRule: String, // "once" | "hourly" | "daily" | "weekly"
    val intervalHours: Int = 0,
    val scheduleLabel: String,
    val dayOfWeek: Int = 0, // Calendar.SUNDAY..SATURDAY when weekly
    val hourOfDay: Int = 9,
    val minute: Int = 0,
)

/**
 * Deterministic natural-language reminder parser for schedules like:
 * - "remind me every Friday at 6 PM to back up photos"
 * - "every 2 hours drink water"
 * - "daily at 7:30 am stretch"
 * - "tomorrow at 9 pm call mom"
 * - "in 30 minutes check oven"
 */
object SmartReminderParser {
    private val DAY_MAP = mapOf(
        "sunday" to Calendar.SUNDAY, "sun" to Calendar.SUNDAY,
        "monday" to Calendar.MONDAY, "mon" to Calendar.MONDAY,
        "tuesday" to Calendar.TUESDAY, "tue" to Calendar.TUESDAY, "tues" to Calendar.TUESDAY,
        "wednesday" to Calendar.WEDNESDAY, "wed" to Calendar.WEDNESDAY,
        "thursday" to Calendar.THURSDAY, "thu" to Calendar.THURSDAY, "thur" to Calendar.THURSDAY, "thurs" to Calendar.THURSDAY,
        "friday" to Calendar.FRIDAY, "fri" to Calendar.FRIDAY,
        "saturday" to Calendar.SATURDAY, "sat" to Calendar.SATURDAY,
    )

    fun parse(rawInput: String, nowMillis: Long = System.currentTimeMillis()): ParsedSmartReminder {
        val cleaned = rawInput.trim()
        val lower = cleaned.lowercase(Locale.US)

        // 1. "every N hours"
        Regex("""every\s+(\d{1,2})\s*(?:hour|hours|hr|hrs)""").find(lower)?.let { m ->
            val hours = m.groupValues[1].toIntOrNull()?.coerceIn(1, 24) ?: 2
            val trigger = nowMillis + hours * 3_600_000L
            val task = stripPhrase(cleaned, m.value)
            return ParsedSmartReminder(
                instruction = task.ifBlank { "Hourly reminder" },
                triggerAtMillis = trigger,
                repeatRule = "hourly",
                intervalHours = hours,
                scheduleLabel = "Every $hours hr${if (hours == 1) "" else "s"}",
            )
        }

        // 2. "in N minutes / hours"
        Regex("""in\s+(\d{1,3})\s*(minute|minutes|min|mins|hour|hours|hr|hrs)""").find(lower)?.let { m ->
            val n = m.groupValues[1].toIntOrNull()?.coerceIn(1, 1440) ?: 15
            val unit = m.groupValues[2]
            val isHours = unit.startsWith("h")
            val trigger = nowMillis + if (isHours) n * 3_600_000L else n * 60_000L
            val task = stripPhrase(cleaned, m.value)
            return ParsedSmartReminder(
                instruction = task.ifBlank { "Reminder" },
                triggerAtMillis = trigger,
                repeatRule = "once",
                scheduleLabel = formatTimeLabel(trigger, prefix = "At "),
            )
        }

        // Extract optional clock time like "6 pm", "7:30am", "18:00"
        val timeMatch = Regex("""(?:at\s+)?(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b|(?:at\s+)(\d{1,2}):(\d{2})\b""").find(lower)
        val parsedHour: Int
        val parsedMinute: Int
        if (timeMatch != null) {
            if (timeMatch.groupValues[1].isNotEmpty()) {
                var h = timeMatch.groupValues[1].toIntOrNull() ?: 9
                val min = timeMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
                val ampm = timeMatch.groupValues[3]
                if (ampm == "pm" && h in 1..11) h += 12
                if (ampm == "am" && h == 12) h = 0
                parsedHour = h.coerceIn(0, 23)
                parsedMinute = min
            } else {
                parsedHour = (timeMatch.groupValues[4].toIntOrNull() ?: 9).coerceIn(0, 23)
                parsedMinute = (timeMatch.groupValues[5].toIntOrNull() ?: 0).coerceIn(0, 59)
            }
        } else {
            parsedHour = 9
            parsedMinute = 0
        }

        // 3. Weekly ("every Friday ...")
        val weeklyMatch = Regex("""every\s+(sunday|sun|monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat)\b""").find(lower)
        if (weeklyMatch != null) {
            val dayName = weeklyMatch.groupValues[1]
            val dow = DAY_MAP[dayName] ?: Calendar.MONDAY
            val trigger = nextWeeklyMillis(nowMillis, dow, parsedHour, parsedMinute)
            var task = stripPhrase(cleaned, weeklyMatch.value)
            if (timeMatch != null) task = stripPhrase(task, timeMatch.value)
            val prettyDay = dayDisplayName(dow)
            return ParsedSmartReminder(
                instruction = task.ifBlank { "Weekly reminder" },
                triggerAtMillis = trigger,
                repeatRule = "weekly",
                dayOfWeek = dow,
                hourOfDay = parsedHour,
                minute = parsedMinute,
                scheduleLabel = "Every $prettyDay, ${formatClock(parsedHour, parsedMinute)}",
            )
        }

        // 4. Daily ("every day", "daily")
        val dailyMatch = Regex("""\b(every\s+day|daily|each\s+day)\b""").find(lower)
        if (dailyMatch != null) {
            val trigger = nextDailyMillis(nowMillis, parsedHour, parsedMinute)
            var task = stripPhrase(cleaned, dailyMatch.value)
            if (timeMatch != null) task = stripPhrase(task, timeMatch.value)
            return ParsedSmartReminder(
                instruction = task.ifBlank { "Daily reminder" },
                triggerAtMillis = trigger,
                repeatRule = "daily",
                hourOfDay = parsedHour,
                minute = parsedMinute,
                scheduleLabel = "Daily at ${formatClock(parsedHour, parsedMinute)}",
            )
        }

        // 5. Tomorrow or specific clock time once
        val tomorrowMatch = Regex("""\btomorrow\b""").find(lower)
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, parsedHour)
            set(Calendar.MINUTE, parsedMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (tomorrowMatch != null) {
                add(Calendar.DAY_OF_YEAR, 1)
            } else if (timeInMillis <= nowMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        var task = cleaned
        if (tomorrowMatch != null) task = stripPhrase(task, tomorrowMatch.value)
        if (timeMatch != null) task = stripPhrase(task, timeMatch.value)
        val label = if (tomorrowMatch != null) {
            "Tomorrow at ${formatClock(parsedHour, parsedMinute)}"
        } else if (timeMatch != null) {
            formatTimeLabel(cal.timeInMillis, prefix = "At ")
        } else {
            "Once (${formatClock(parsedHour, parsedMinute)})"
        }
        return ParsedSmartReminder(
            instruction = task.ifBlank { "Reminder" },
            triggerAtMillis = cal.timeInMillis,
            repeatRule = "once",
            hourOfDay = parsedHour,
            minute = parsedMinute,
            scheduleLabel = label,
        )
    }

    fun computeNextOccurrence(
        repeatRule: String,
        intervalHours: Int,
        previousTriggerMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): Long? {
        val base = maxOf(previousTriggerMillis, nowMillis)
        return when (repeatRule.lowercase(Locale.US)) {
            "hourly" -> base + intervalHours.coerceAtLeast(1) * 3_600_000L
            "daily" -> Calendar.getInstance().apply {
                timeInMillis = previousTriggerMillis
                while (timeInMillis <= nowMillis + 1000L) add(Calendar.DAY_OF_YEAR, 1)
            }.timeInMillis
            "weekly" -> Calendar.getInstance().apply {
                timeInMillis = previousTriggerMillis
                while (timeInMillis <= nowMillis + 1000L) add(Calendar.WEEK_OF_YEAR, 1)
            }.timeInMillis
            "weekdays" -> Calendar.getInstance().apply {
                timeInMillis = previousTriggerMillis
                do {
                    add(Calendar.DAY_OF_YEAR, 1)
                } while (
                    timeInMillis <= nowMillis + 1000L ||
                    get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ||
                    get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
                )
            }.timeInMillis
            else -> null
        }
    }

    private fun nextDailyMillis(nowMillis: Long, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis) add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun nextWeeklyMillis(nowMillis: Long, targetDow: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            var guard = 0
            while ((get(Calendar.DAY_OF_WEEK) != targetDow || timeInMillis <= nowMillis) && guard < 8) {
                add(Calendar.DAY_OF_YEAR, 1)
                guard++
            }
        }
        return cal.timeInMillis
    }

    private fun stripPhrase(source: String, phrase: String): String {
        val without = source.replace(Regex(Regex.escape(phrase), RegexOption.IGNORE_CASE), " ")
        return without
            .replace(Regex("""^\s*(?:remind me(?:\s+to)?|set a? ?reminder(?:\s+to)?|to)\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:to|at)\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
    }

    private fun dayDisplayName(dow: Int): String = when (dow) {
        Calendar.SUNDAY -> "Sun"
        Calendar.MONDAY -> "Mon"
        Calendar.TUESDAY -> "Tue"
        Calendar.WEDNESDAY -> "Wed"
        Calendar.THURSDAY -> "Thu"
        Calendar.FRIDAY -> "Fri"
        Calendar.SATURDAY -> "Sat"
        else -> "Day"
    }

    private fun formatClock(hour: Int, minute: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }
        return SimpleDateFormat("h:mm a", Locale.US).format(cal.time)
    }

    private fun formatTimeLabel(millis: Long, prefix: String = ""): String =
        prefix + SimpleDateFormat("h:mm a", Locale.US).format(Date(millis))
}
