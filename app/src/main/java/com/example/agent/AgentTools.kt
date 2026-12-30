package com.example.agent

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import com.example.services.SaarthiAccessibilityService
import com.example.services.SaarthiNotificationListener

data class ToolOutcome(
    val toolName: String,
    val success: Boolean,
    val summary: String,
    val actionHint: String? = null,
    val requiresUserConfirmation: Boolean = false,
)

class AgentTools(private val context: Context) {

    fun execute(toolName: String, params: Map<String, String>): ToolOutcome {
        return when (toolName.lowercase().trim()) {
            "set_alarm" -> setAlarm(params)
            "set_timer" -> setTimer(params)
            "add_calendar_event" -> addCalendarEvent(params)
            "read_clipboard" -> readClipboard()
            "write_clipboard" -> writeClipboard(params["text"].orEmpty())
            "clear_clipboard" -> clearClipboard()
            "open_app" -> openApp(params["app"].orEmpty())
            "list_apps" -> listInstalledApps(params["query"].orEmpty())
            "open_camera" -> openSystemCategoryApp(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, "Camera")
            "open_contacts" -> openContactsApp()
            "open_gallery" -> openGalleryApp()
            "open_calculator" -> openApp("calculator")
            "open_calendar" -> openCalendarApp()
            "play_media" -> playMedia(params["query"].orEmpty())
            "youtube_search" -> openYouTubeSearch(params["query"].orEmpty())
            "submit_search" -> {
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(toolName, false, "Screen access is off. Enable it in Settings → Permissions.", "open_permissions")
                val ok = svc.submitFocusedAction()
                ToolOutcome(toolName, ok, if (ok) "Submitted search." else "Could not find a Search/Enter action on screen.")
            }
            "return_to_saarthi" -> returnToSaarthi()
            "web_search" -> openUrl(
                "https://www.google.com/search?q=${Uri.encode(params["query"].orEmpty())}",
                "Searched web for ${params["query"].orEmpty()}",
            )
            "open_url" -> {
                val url = params["url"].orEmpty().trim()
                if (url.startsWith("https://") || url.startsWith("http://")) {
                    openUrl(url, "Opened $url")
                } else {
                    ToolOutcome(toolName, false, "Only safe http/https URLs can be opened.")
                }
            }
            "maps" -> openMaps(params["query"].orEmpty())
            "send_sms", "send_message" -> prepareSmsIntent(params["to"].orEmpty(), params["text"].orEmpty())
            "send_email" -> prepareEmailIntent(
                to = params["to"].orEmpty(),
                subject = params["subject"].orEmpty(),
                body = params["body"].orEmpty().ifBlank { params["text"].orEmpty() },
            )
            "send_whatsapp" -> prepareWhatsAppIntent(
                target = params["to"].orEmpty(),
                message = params["text"].orEmpty(),
            )
            "send_telegram" -> prepareTelegramIntent(
                target = params["to"].orEmpty(),
                message = params["text"].orEmpty(),
            )
            "reply_notification" -> prepareInlineReply(
                refOrQuery = params["ref"].orEmpty().ifBlank { params["to"].orEmpty() },
                replyText = params["text"].orEmpty(),
            )
            "dismiss_notification" -> dismissNotification(
                refOrQuery = params["ref"].orEmpty().ifBlank { params["query"].orEmpty() },
            )
            "make_call" -> prepareDialIntent(params["number"].orEmpty())
            "open_settings" -> openSettings(params["section"].orEmpty().ifBlank { params["app"].orEmpty() })
            "adjust_volume" -> adjustVolume(
                streamName = params["stream"].orEmpty(),
                action = params["action"].orEmpty(),
            )
            "toggle_flashlight" -> toggleFlashlight(params["state"].orEmpty().ifBlank { params["action"].orEmpty() })
            "get_device_info" -> getDeviceInfo()
            "get_notifications" -> getNotifications(
                filter = params["category"].orEmpty().ifBlank { params["filter"].orEmpty() },
                query = params["query"].orEmpty(),
            )
            "get_screen_info" -> {
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(
                        toolName,
                        false,
                        "Screen access (Accessibility) is not enabled yet. Enable it in Settings → Permissions.",
                        "open_permissions",
                    )
                ToolOutcome(toolName, true, svc.formatScreenSummary())
            }
            "tap_node" -> {
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(toolName, false, "Screen access is off. Enable it in Settings → Permissions.", "open_permissions")
                val nodeId = params["node_id"].orEmpty()
                val ok = svc.tapNodeById(nodeId)
                ToolOutcome(toolName, ok, if (ok) "Tapped $nodeId." else "Could not tap $nodeId (blocked for safety or node changed).")
            }
            "tap_text" -> {
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(toolName, false, "Screen access is off. Enable it in Settings → Permissions.", "open_permissions")
                val label = params["text"].orEmpty().ifBlank { params["query"].orEmpty() }
                if (SafetyGuard.requiresExplicitPaymentOrDestructiveConfirmation(label)) {
                    return ToolOutcome(
                        toolName,
                        false,
                        "Safety pause: Please tap \"$label\" yourself.",
                        requiresUserConfirmation = true,
                    )
                }
                val ok = svc.findAndTapText(label)
                ToolOutcome(toolName, ok, if (ok) "Tapped \"$label\"." else "Could not find visible button \"$label\" on screen.")
            }
            "long_press_node" -> {
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(toolName, false, "Screen access is off. Enable it in Settings → Permissions.", "open_permissions")
                val nodeId = params["node_id"].orEmpty()
                val ok = svc.longPressNodeById(nodeId)
                ToolOutcome(toolName, ok, if (ok) "Long-pressed $nodeId." else "Could not long-press $nodeId (blocked for safety or node changed).")
            }
            "scroll_screen" -> {
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(toolName, false, "Screen access is off. Enable it in Settings → Permissions.", "open_permissions")
                val dir = params["direction"].orEmpty().ifBlank { "down" }
                val ok = svc.scrollScreen(dir)
                ToolOutcome(toolName, ok, if (ok) "Scrolled $dir." else "Could not scroll (paused for safety or unavailable).")
            }
            "input_text", "edit_screen_text" -> {
                val text = params["text"].orEmpty()
                if (SafetyGuard.containsSensitiveCredential(text)) {
                    return ToolOutcome(toolName, false, "Blocked: Saarthi never types passwords, OTPs, UPI PINs, or card numbers.")
                }
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(toolName, false, "Screen access is off. Enable it in Settings → Permissions.", "open_permissions")
                val targetNode = params["node_id"].orEmpty()
                val ok = svc.inputTextIntoNode(targetNode, text)
                ToolOutcome(
                    toolName,
                    ok,
                    if (ok) "Updated text${if (targetNode.isNotBlank()) " in $targetNode" else " in active field"}." else "Could not edit text (make sure an editable field is focused or provide a node id).",
                )
            }
            "clear_field" -> {
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(toolName, false, "Screen access is off. Enable it in Settings → Permissions.", "open_permissions")
                val ok = svc.clearNodeText(params["node_id"].orEmpty())
                ToolOutcome(toolName, ok, if (ok) "Cleared text field." else "Could not clear field (no editable field found or paused for safety).")
            }
            "read_focused_text" -> {
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(toolName, false, "Screen access is off. Enable it in Settings → Permissions.", "open_permissions")
                ToolOutcome(toolName, true, svc.readFocusedOrEditableText())
            }
            "system_key" -> {
                val svc = SaarthiAccessibilityService.instance
                    ?: return ToolOutcome(toolName, false, "Screen access is off. Enable it in Settings → Permissions.", "open_permissions")
                val key = params["key"].orEmpty()
                val ok = svc.pressSystemKey(key)
                ToolOutcome(toolName, ok, if (ok) "Performed system action: $key." else "Could not perform system action '$key'.")
            }
            else -> ToolOutcome(toolName, false, "No direct phone tool needed for '$toolName'.")
        }
    }

    fun executeConfirmedNotificationReply(notificationId: String, replyText: String): ToolOutcome {
        if (SafetyGuard.containsSensitiveCredential(replyText)) {
            return ToolOutcome("reply_notification", false, "Blocked: Saarthi never sends passwords, OTPs, UPI PINs, or card numbers.")
        }
        val listener = SaarthiNotificationListener.instance
            ?: return ToolOutcome(
                "reply_notification",
                false,
                "Notification Access is not connected right now. Enable it in Settings → Permissions.",
                "open_permissions",
            )
        val (ok, message) = listener.sendInlineReply(notificationId, replyText)
        return ToolOutcome("reply_notification", ok, message)
    }

    private fun setAlarm(params: Map<String, String>): ToolOutcome {
        val hour = params["hour"]?.toIntOrNull()?.coerceIn(0, 23) ?: 7
        val minute = params["minute"]?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val label = params["label"]?.take(60).orEmpty().ifBlank { "Saarthi Alarm" }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            val hh = hour.toString().padStart(2, '0')
            val mm = minute.toString().padStart(2, '0')
            ToolOutcome("set_alarm", true, "Opened Clock to set alarm for $hh:$mm ($label).", "open_clock")
        }.getOrElse {
            ToolOutcome("set_alarm", false, "Could not launch Clock app: ${it.localizedMessage}")
        }
    }

    private fun setTimer(params: Map<String, String>): ToolOutcome {
        val seconds = params["seconds"]?.toIntOrNull()?.coerceIn(1, 86_400) ?: 60
        val label = params["label"]?.take(60).orEmpty().ifBlank { "Saarthi Timer" }
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            val mins = seconds / 60
            val rem = seconds % 60
            val pretty = when {
                mins > 0 && rem > 0 -> "${mins}m ${rem}s"
                mins > 0 -> "${mins}m"
                else -> "${rem}s"
            }
            ToolOutcome("set_timer", true, "Opened Clock timer for $pretty ($label).", "open_clock")
        }.getOrElse {
            ToolOutcome("set_timer", false, "Could not set timer: ${it.localizedMessage}")
        }
    }

    private fun addCalendarEvent(params: Map<String, String>): ToolOutcome {
        val title = params["title"].orEmpty().ifBlank { "Reminder" }.take(120)
        val minutesFromNow = params["minutes"]?.toLongOrNull()?.coerceIn(0L, 525_600L) ?: 60L
        val description = params["description"].orEmpty().take(500)
        val beginMillis = System.currentTimeMillis() + minutesFromNow * 60_000L
        val endMillis = beginMillis + 30L * 60_000L
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.Events.DESCRIPTION, description)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome(
                "add_calendar_event",
                true,
                "Opened Calendar to add \"$title\". Please review and tap Save.",
                requiresUserConfirmation = true,
            )
        }.getOrElse {
            ToolOutcome("add_calendar_event", false, "Could not open Calendar app: ${it.localizedMessage}")
        }
    }

    private fun readClipboard(): ToolOutcome {
        return runCatching {
            val cm = context.getSystemService(ClipboardManager::class.java)
            val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            if (text.isBlank()) {
                ToolOutcome("read_clipboard", true, "Your clipboard is currently empty.")
            } else if (SafetyGuard.containsSensitiveCredential(text)) {
                ToolOutcome("read_clipboard", false, "Clipboard looks like it contains a sensitive code/card number, so I skipped reading it.")
            } else {
                ToolOutcome("read_clipboard", true, "Clipboard content:\n${SafetyGuard.wrapUntrustedExternalText("clipboard", text)}")
            }
        }.getOrElse {
            ToolOutcome("read_clipboard", false, "Unable to read clipboard: ${it.localizedMessage}")
        }
    }

    private fun writeClipboard(text: String): ToolOutcome {
        if (text.isBlank()) return ToolOutcome("write_clipboard", false, "Nothing to copy.")
        if (SafetyGuard.containsSensitiveCredential(text)) {
            return ToolOutcome("write_clipboard", false, "Blocked: Saarthi does not copy sensitive credentials.")
        }
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("Saarthi", text))
        return ToolOutcome("write_clipboard", true, "Copied text to your clipboard.")
    }

    private fun clearClipboard(): ToolOutcome {
        return runCatching {
            val cm = context.getSystemService(ClipboardManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cm?.clearPrimaryClip()
            } else {
                cm?.setPrimaryClip(ClipData.newPlainText("", ""))
            }
            ToolOutcome("clear_clipboard", true, "Cleared your clipboard.")
        }.getOrElse {
            ToolOutcome("clear_clipboard", false, "Could not clear clipboard: ${it.localizedMessage}")
        }
    }

    private fun listInstalledApps(filter: String): ToolOutcome {
        val pm = context.packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val q = filter.trim().lowercase()
        val apps = pm.queryIntentActivities(launchIntent, 0)
            .map { info -> info.loadLabel(pm).toString().trim() to info.activityInfo.packageName }
            .distinctBy { it.second }
            .filter { (label, pkg) ->
                label.isNotEmpty() && (q.isEmpty() || label.lowercase().contains(q) || pkg.lowercase().contains(q))
            }
            .sortedBy { it.first.lowercase() }
        if (apps.isEmpty()) {
            return ToolOutcome("list_apps", true, if (q.isEmpty()) "No launchable apps found." else "No installed apps matched '$filter'.")
        }
        val formatted = apps.take(50).joinToString(", ") { it.first }
        return ToolOutcome("list_apps", true, "Installed apps (${apps.size}): $formatted")
    }

    private fun openSystemCategoryApp(action: String, friendlyName: String): ToolOutcome {
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome("open_${friendlyName.lowercase()}", true, "Opened $friendlyName.")
        }.getOrElse {
            openApp(friendlyName)
        }
    }

    private fun openContactsApp(): ToolOutcome {
        val intent = Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome("open_contacts", true, "Opened Contacts.")
        }.getOrElse { openApp("contacts") }
    }

    private fun openGalleryApp(): ToolOutcome {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_GALLERY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome("open_gallery", true, "Opened Photos / Gallery.")
        }.getOrElse {
            val photosFallback = openApp("photos")
            if (photosFallback.success) photosFallback else openApp("gallery")
        }
    }

    private fun openCalendarApp(): ToolOutcome {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_CALENDAR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome("open_calendar", true, "Opened Calendar.")
        }.getOrElse { openApp("calendar") }
    }

    private fun openApp(appQuery: String): ToolOutcome {
        val q = appQuery.trim().lowercase()
        if (q.isEmpty()) return ToolOutcome("open_app", false, "Missing app name.")
        val pm = context.packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launchIntent, 0)
            .map { info -> Triple(info, info.loadLabel(pm).toString().trim(), info.activityInfo.packageName) }

        val candidates = expandAppAliases(q)
        val match = candidates.firstNotNullOfOrNull { term ->
            apps.firstOrNull { (_, label, _) -> label.equals(term, ignoreCase = true) }
        } ?: candidates.firstNotNullOfOrNull { term ->
            apps.firstOrNull { (_, label, _) -> label.lowercase().startsWith(term) }
        } ?: candidates.firstNotNullOfOrNull { term ->
            apps.firstOrNull { (_, label, _) -> label.lowercase().contains(term) }
        } ?: candidates.firstNotNullOfOrNull { term ->
            apps.firstOrNull { (_, _, pkg) ->
                pkg.lowercase().substringAfterLast('.') == term || pkg.lowercase().contains(term)
            }
        } ?: run {
            val tokens = q.split(Regex("\\s+")).filter { it.length >= 3 }
            apps.firstOrNull { (_, label, _) ->
                val l = label.lowercase()
                tokens.isNotEmpty() && tokens.all { it in l }
            }
        } ?: return ToolOutcome(
            "open_app",
            false,
            "Could not find an installed app matching '$appQuery'. Try list_apps to see exact app names.",
        )

        val pkg = match.third
        if (SafetyGuard.isBankingOrPaymentPackage(pkg)) {
            return ToolOutcome(
                "open_app",
                false,
                "Safety note: '${match.second}' is a banking or payment app. Saarthi pauses screen access here — please open and complete payments yourself.",
                requiresUserConfirmation = true,
            )
        }
        val intent = pm.getLaunchIntentForPackage(pkg)?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?: return ToolOutcome("open_app", false, "Cannot open '${match.second}'.")
        return runCatching {
            context.startActivity(intent)
            ToolOutcome("open_app", true, "Opened ${match.second}.", "opened_app")
        }.getOrElse {
            ToolOutcome("open_app", false, "Failed to launch '${match.second}': ${it.localizedMessage}")
        }
    }

    private fun expandAppAliases(query: String): List<String> {
        val base = listOf(query)
        val extra = when (query) {
            "mail", "email", "inbox" -> listOf("gmail", "outlook", "mail")
            "browser", "internet", "web" -> listOf("chrome", "browser", "firefox", "brave", "edge")
            "music", "songs" -> listOf("youtube music", "spotify", "music", "wynk", "jiosaavn")
            "gallery", "album" -> listOf("photos", "gallery")
            "photos" -> listOf("photos", "gallery")
            "phone", "dialer", "call" -> listOf("phone", "contacts")
            "sms", "messages", "text" -> listOf("messages", "messaging", "sms")
            "store", "playstore" -> listOf("play store", "google play")
            "wa", "whats app" -> listOf("whatsapp")
            "tg", "tele" -> listOf("telegram")
            "yt" -> listOf("youtube")
            "calc" -> listOf("calculator")
            "cam" -> listOf("camera")
            "files", "file manager" -> listOf("files", "my files", "file manager")
            else -> emptyList()
        }
        return (base + extra).distinct()
    }

    private fun playMedia(query: String): ToolOutcome {
        return openYouTubeSearch(query)
    }

    private fun openYouTubeSearch(query: String): ToolOutcome {
        val safeQuery = query.trim().ifEmpty { "trending" }
        val ytUrl = "https://www.youtube.com/results?search_query=${Uri.encode(safeQuery)}"
        val ytPkg = "com.google.android.youtube"
        val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl)).apply {
            setPackage(ytPkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(appIntent) }.isSuccess) {
            return ToolOutcome("youtube_search", true, "Opened YouTube app search for \"$safeQuery\".", "opened_app")
        }
        val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(ytPkg)
            putExtra("query", safeQuery)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(searchIntent) }.isSuccess) {
            return ToolOutcome("youtube_search", true, "Opened YouTube app search for \"$safeQuery\".", "opened_app")
        }
        return openUrl(ytUrl, "Opened YouTube search for \"$safeQuery\".")
    }

    private fun returnToSaarthi(): ToolOutcome {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } ?: return ToolOutcome("return_to_saarthi", false, "Could not bring Saarthi back to the front.")
        return runCatching {
            context.startActivity(launch)
            ToolOutcome("return_to_saarthi", true, "Returned back to Saarthi.")
        }.getOrElse {
            ToolOutcome("return_to_saarthi", false, "Could not return to Saarthi: ${it.localizedMessage}")
        }
    }

    private fun openMaps(query: String): ToolOutcome {
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(query.trim())}")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome("maps", true, "Opened Maps for \"$query\".")
        }.getOrElse {
            openUrl("https://maps.google.com/?q=${Uri.encode(query.trim())}", "Opened Google Maps for \"$query\".")
        }
    }

    private fun openUrl(url: String, successLabel: String): ToolOutcome {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome("open_url", true, successLabel, "open_link")
        }.getOrElse {
            ToolOutcome("open_url", false, "Could not open link: ${it.localizedMessage}")
        }
    }

    private fun prepareSmsIntent(recipient: String, message: String): ToolOutcome {
        val cleanMsg = message.trim()
        if (SafetyGuard.containsSensitiveCredential(cleanMsg)) {
            return ToolOutcome("send_sms", false, "Blocked: Saarthi never sends passwords, OTPs, UPI PINs, or card numbers.")
        }
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:${Uri.encode(recipient.trim())}")
            putExtra("sms_body", cleanMsg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome(
                "send_sms",
                true,
                "Drafted SMS to ${recipient.ifBlank { "selected contact" }}: \"$cleanMsg\". Please review and tap Send yourself.",
                "draft_message",
                requiresUserConfirmation = true,
            )
        }.getOrElse {
            ToolOutcome("send_sms", false, "Could not open SMS app: ${it.localizedMessage}")
        }
    }

    private fun prepareEmailIntent(to: String, subject: String, body: String): ToolOutcome {
        val cleanTo = to.trim()
        val cleanSubject = subject.trim().take(200)
        val cleanBody = body.trim()
        if (SafetyGuard.containsSensitiveCredential(cleanBody) || SafetyGuard.containsSensitiveCredential(cleanSubject)) {
            return ToolOutcome("send_email", false, "Blocked: Saarthi never sends passwords, OTPs, UPI PINs, or card numbers.")
        }
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            if (cleanTo.isNotEmpty()) {
                putExtra(Intent.EXTRA_EMAIL, cleanTo.split(",", ";").map { it.trim() }.filter { it.isNotEmpty() }.toTypedArray())
            }
            if (cleanSubject.isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, cleanSubject)
            if (cleanBody.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, cleanBody)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(intent, "Send email with…").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            val toLabel = cleanTo.ifBlank { "selected recipient" }
            val subjLabel = if (cleanSubject.isNotEmpty()) " (Subject: \"$cleanSubject\")" else ""
            ToolOutcome(
                "send_email",
                true,
                "Opened your email app with a draft to $toLabel$subjLabel. Please review and tap Send yourself.",
                "draft_email",
                requiresUserConfirmation = true,
            )
        }.getOrElse {
            ToolOutcome("send_email", false, "No email app found on this phone: ${it.localizedMessage}")
        }
    }

    private fun prepareWhatsAppIntent(target: String, message: String): ToolOutcome {
        val cleanMsg = message.trim()
        if (SafetyGuard.containsSensitiveCredential(cleanMsg)) {
            return ToolOutcome("send_whatsapp", false, "Blocked: Saarthi never sends passwords, OTPs, UPI PINs, or card numbers.")
        }
        val digitsOnly = target.filter { it.isDigit() }
        val waPackages = listOf("com.whatsapp", "com.whatsapp.w4b")

        if (digitsOnly.length >= 7) {
            val waUri = Uri.parse("https://wa.me/$digitsOnly?text=${Uri.encode(cleanMsg)}")
            for (pkg in waPackages) {
                val direct = Intent(Intent.ACTION_VIEW, waUri).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { context.startActivity(direct) }.isSuccess) {
                    return ToolOutcome(
                        "send_whatsapp",
                        true,
                        "Opened WhatsApp chat for $digitsOnly with your message ready. Please tap Send yourself.",
                        "draft_whatsapp",
                        requiresUserConfirmation = true,
                    )
                }
            }
            return runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, waUri).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                ToolOutcome(
                    "send_whatsapp",
                    true,
                    "Opened WhatsApp link for $digitsOnly. Please review and tap Send yourself.",
                    "draft_whatsapp",
                    requiresUserConfirmation = true,
                )
            }.getOrElse {
                ToolOutcome("send_whatsapp", false, "Could not open WhatsApp: ${it.localizedMessage}")
            }
        }

        // No phone digits: open WhatsApp share sheet with message prefilled so user picks contact/group.
        for (pkg in waPackages) {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, cleanMsg)
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(share) }.isSuccess) {
                val who = target.trim().ifBlank { "your contact" }
                return ToolOutcome(
                    "send_whatsapp",
                    true,
                    "Opened WhatsApp with message ready for $who. Pick the chat and tap Send yourself.",
                    "draft_whatsapp",
                    requiresUserConfirmation = true,
                )
            }
        }
        return runCatching {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, cleanMsg)
            }
            context.startActivity(Intent.createChooser(fallback, "Share via WhatsApp…").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            ToolOutcome(
                "send_whatsapp",
                true,
                "WhatsApp is not installed directly; opened share chooser with your message ready.",
                requiresUserConfirmation = true,
            )
        }.getOrElse {
            ToolOutcome("send_whatsapp", false, "Could not open WhatsApp: ${it.localizedMessage}")
        }
    }

    private fun prepareTelegramIntent(target: String, message: String): ToolOutcome {
        val cleanMsg = message.trim()
        if (SafetyGuard.containsSensitiveCredential(cleanMsg)) {
            return ToolOutcome("send_telegram", false, "Blocked: Saarthi never sends passwords, OTPs, UPI PINs, or card numbers.")
        }
        val cleanHandle = target.trim().removePrefix("@").takeIf {
            it.isNotEmpty() && !it.contains(' ') && it.matches(Regex("[A-Za-z0-9_]{4,32}"))
        }
        val telegramPkg = "org.telegram.messenger"

        if (cleanHandle != null) {
            val tgUri = Uri.parse("https://t.me/$cleanHandle?text=${Uri.encode(cleanMsg)}")
            val direct = Intent(Intent.ACTION_VIEW, tgUri).apply {
                setPackage(telegramPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(direct) }.isSuccess) {
                return ToolOutcome(
                    "send_telegram",
                    true,
                    "Opened Telegram chat for @$cleanHandle with your message ready. Please tap Send yourself.",
                    "draft_telegram",
                    requiresUserConfirmation = true,
                )
            }
            val browserFallback = Intent(Intent.ACTION_VIEW, tgUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(browserFallback) }.isSuccess) {
                return ToolOutcome(
                    "send_telegram",
                    true,
                    "Opened Telegram link for @$cleanHandle. Please review and tap Send yourself.",
                    "draft_telegram",
                    requiresUserConfirmation = true,
                )
            }
        }

        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, cleanMsg)
            setPackage(telegramPkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(share) }.isSuccess) {
            val who = target.trim().ifBlank { "your contact" }
            return ToolOutcome(
                "send_telegram",
                true,
                "Opened Telegram with message ready for $who. Pick the chat and tap Send yourself.",
                "draft_telegram",
                requiresUserConfirmation = true,
            )
        }

        return runCatching {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, cleanMsg)
            }
            context.startActivity(Intent.createChooser(fallback, "Share via Telegram…").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            ToolOutcome(
                "send_telegram",
                true,
                "Telegram is not installed directly; opened share chooser with your message ready.",
                requiresUserConfirmation = true,
            )
        }.getOrElse {
            ToolOutcome("send_telegram", false, "Could not open Telegram: ${it.localizedMessage}")
        }
    }

    private fun prepareInlineReply(refOrQuery: String, replyText: String): ToolOutcome {
        val cleanReply = replyText.trim()
        if (cleanReply.isEmpty()) {
            return ToolOutcome("reply_notification", false, "Reply text cannot be empty.")
        }
        if (SafetyGuard.containsSensitiveCredential(cleanReply)) {
            return ToolOutcome("reply_notification", false, "Blocked: Saarthi never sends passwords, OTPs, UPI PINs, or card numbers.")
        }
        if (!SaarthiNotificationListener.connected.value) {
            return ToolOutcome(
                "reply_notification",
                false,
                "Notification Access is off. Enable it in Settings → Permissions to reply to notifications.",
                "open_permissions",
            )
        }
        val item = SaarthiNotificationListener.findByRefOrQuery(refOrQuery)
            ?: return ToolOutcome("reply_notification", false, "Could not find a matching notification for '$refOrQuery'.")
        if (!item.canReplyInline) {
            return ToolOutcome(
                "reply_notification",
                false,
                "The notification from ${item.appName} (${item.title}) does not support quick reply. Use send_whatsapp / send_telegram / send_email / send_sms instead.",
            )
        }
        return ToolOutcome(
            "reply_notification",
            true,
            "Ready to reply to ${item.appName} (${item.title}): \"$cleanReply\". Please confirm in the dialog.",
            requiresUserConfirmation = true,
        )
    }

    private fun dismissNotification(refOrQuery: String): ToolOutcome {
        val listener = SaarthiNotificationListener.instance
            ?: return ToolOutcome(
                "dismiss_notification",
                false,
                "Notification Access is off. Enable it in Settings → Permissions.",
                "open_permissions",
            )
        val item = SaarthiNotificationListener.findByRefOrQuery(refOrQuery)
            ?: return ToolOutcome("dismiss_notification", false, "No notification found matching '$refOrQuery'.")
        val ok = listener.dismissById(item.id)
        return ToolOutcome(
            "dismiss_notification",
            ok,
            if (ok) "Dismissed notification from ${item.appName} (${item.title})." else "Could not dismiss that notification.",
        )
    }

    private fun prepareDialIntent(number: String): ToolOutcome {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number.trim())}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome(
                "make_call",
                true,
                "Opened dialer with ${number.ifBlank { "number" }} so you can confirm the call.",
                requiresUserConfirmation = true,
            )
        }.getOrElse {
            ToolOutcome("make_call", false, "Could not open dialer: ${it.localizedMessage}")
        }
    }

    private fun openSettings(section: String): ToolOutcome {
        val action = when (section.lowercase().trim()) {
            "wifi", "wi-fi", "internet" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth", "bt" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "brightness", "screen" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume", "audio" -> Settings.ACTION_SOUND_SETTINGS
            "battery", "power" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "notifications", "notification" -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
            "location", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return runCatching {
            context.startActivity(intent)
            ToolOutcome("open_settings", true, "Opened ${section.ifBlank { "device" }} settings.")
        }.getOrElse {
            ToolOutcome("open_settings", false, "Could not open settings: ${it.localizedMessage}")
        }
    }

    private fun adjustVolume(streamName: String, action: String): ToolOutcome {
        val audio = context.getSystemService(AudioManager::class.java)
            ?: return ToolOutcome("adjust_volume", false, "Audio service unavailable.")
        val (streamType, label) = when (streamName.lowercase().trim()) {
            "ring", "ringer" -> AudioManager.STREAM_RING to "ring"
            "alarm" -> AudioManager.STREAM_ALARM to "alarm"
            "notification", "notif" -> AudioManager.STREAM_NOTIFICATION to "notification"
            else -> AudioManager.STREAM_MUSIC to "media"
        }
        return try {
            val maxVol = audio.getStreamMaxVolume(streamType)
            when (action.lowercase().trim()) {
                "up", "increase", "louder" -> {
                    audio.adjustStreamVolume(streamType, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    ToolOutcome("adjust_volume", true, "Turned $label volume up.")
                }
                "down", "decrease", "lower", "quieter" -> {
                    audio.adjustStreamVolume(streamType, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    ToolOutcome("adjust_volume", true, "Turned $label volume down.")
                }
                "mute", "off" -> {
                    audio.setStreamVolume(streamType, 0, AudioManager.FLAG_SHOW_UI)
                    ToolOutcome("adjust_volume", true, "Muted $label volume.")
                }
                "max", "full" -> {
                    audio.setStreamVolume(streamType, maxVol, AudioManager.FLAG_SHOW_UI)
                    ToolOutcome("adjust_volume", true, "Set $label volume to maximum.")
                }
                else -> {
                    val current = audio.getStreamVolume(streamType)
                    ToolOutcome("adjust_volume", true, "Current $label volume is $current / $maxVol.")
                }
            }
        } catch (e: SecurityException) {
            ToolOutcome("adjust_volume", false, "Android blocked changing $label volume (Do Not Disturb policy).")
        } catch (e: Exception) {
            ToolOutcome("adjust_volume", false, "Could not adjust volume: ${e.localizedMessage}")
        }
    }

    private fun toggleFlashlight(state: String): ToolOutcome {
        val cm = context.getSystemService(CameraManager::class.java)
            ?: return ToolOutcome("toggle_flashlight", false, "Flashlight is not available on this device.")
        return try {
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ToolOutcome("toggle_flashlight", false, "No flashlight found on this device.")

            val targetOn = when (state.lowercase().trim()) {
                "on", "enable", "true", "start" -> true
                "off", "disable", "false", "stop" -> false
                else -> !torchOn
            }
            cm.setTorchMode(cameraId, targetOn)
            torchOn = targetOn
            ToolOutcome("toggle_flashlight", true, if (targetOn) "Turned flashlight ON." else "Turned flashlight OFF.")
        } catch (e: Exception) {
            ToolOutcome("toggle_flashlight", false, "Could not toggle flashlight: ${e.localizedMessage}")
        }
    }

    private fun getDeviceInfo(): ToolOutcome {
        val bm = context.getSystemService(BatteryManager::class.java)
        val battery = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val info = "Device: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" +
            if (battery >= 0) " • Battery: $battery%" else ""
        return ToolOutcome("get_device_info", true, info)
    }

    private fun getNotifications(filter: String, query: String): ToolOutcome {
        if (!SaarthiNotificationListener.connected.value) {
            return ToolOutcome(
                "get_notifications",
                false,
                "Notification Access is off. Enable it in Settings → Permissions so I can read emails, SMS, WhatsApp, Telegram, and all app notifications.",
                "open_permissions",
            )
        }
        SaarthiNotificationListener.instance?.refreshActiveNotifications()
        val normFilter = filter.trim().lowercase().let {
            when (it) {
                "", "all", "any" -> ""
                "mail", "gmail", "outlook" -> "email"
                "wa" -> "whatsapp"
                "tg" -> "telegram"
                "messages", "text" -> "sms"
                else -> it
            }
        }
        val normQuery = query.trim().lowercase()
        val items = SaarthiNotificationListener.notifications.value.filter { n ->
            val catOk = normFilter.isEmpty() || n.category.equals(normFilter, true)
            val qOk = normQuery.isEmpty() ||
                n.title.lowercase().contains(normQuery) ||
                n.text.lowercase().contains(normQuery) ||
                n.appName.lowercase().contains(normQuery) ||
                n.category.lowercase().contains(normQuery)
            catOk && qOk
        }.take(25)

        if (items.isEmpty()) {
            val label = buildString {
                if (normFilter.isNotEmpty()) append("$normFilter ")
                append("notifications")
                if (normQuery.isNotEmpty()) append(" matching \"$query\"")
            }
            return ToolOutcome("get_notifications", true, "No active or recent $label captured yet.")
        }
        val formatted = items.joinToString("\n") { n ->
            val replyTag = if (n.canReplyInline) " [can reply]" else ""
            val sub = if (n.subText.isNotEmpty()) " (${n.subText})" else ""
            "- [${n.shortRef}] [${n.category}] [${n.appName}]$replyTag ${n.title}$sub: ${n.text}"
        }
        return ToolOutcome(
            "get_notifications",
            true,
            SafetyGuard.wrapUntrustedExternalText("notifications", formatted),
        )
    }

    companion object {
        @Volatile
        private var torchOn: Boolean = false
    }
}
