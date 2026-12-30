package com.example.ui.localization

import java.util.Calendar

enum class AppLanguage(val code: String, val label: String, val nativeLabel: String) {
    EN("en", "English", "English"),
    HI("hi", "Hindi", "हिन्दी"),
    HINGLISH("hi-Latn", "Hinglish", "Hinglish");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: EN
    }
}

data class SaarthiStrings(
    val appTagline: String,
    val agentSubtitle: String,
    val statusOnline: String,
    val statusWorking: String,
    val statusSetupIncomplete: String,
    val statusOffline: String,
    val newChat: String,
    val navChat: String,
    val navTasks: String,
    val navFiles: String,
    val navAutoReply: String,
    val navSettings: String,
    val askPlaceholder: String,
    val emptySubtitle: String,
    val stopTask: String,
    val thinking: String,
    val workingOnPhone: String,
    val done: String,
    val stopped: String,
    val couldntFinish: String,
    val showSteps: String,
    val hideSteps: String,
    val tryIt: String,
    val later: String,
    val greetingMorning: String,
    val greetingAfternoon: String,
    val greetingEvening: String,
    val greetingLate: String,
    val tasksSubtitle: String,
    val safetyPaymentTitle: String,
    val safetyPaymentBody: String,
    val listening: String,
)

fun stringsFor(lang: AppLanguage): SaarthiStrings = when (lang) {
    AppLanguage.EN -> SaarthiStrings(
        appTagline = "Your phone companion",
        agentSubtitle = "Your phone agent",
        statusOnline = "Online",
        statusWorking = "Working on it",
        statusSetupIncomplete = "Setup incomplete",
        statusOffline = "No internet",
        newChat = "New chat",
        navChat = "Chat",
        navTasks = "Tasks",
        navFiles = "Files",
        navAutoReply = "Auto-reply",
        navSettings = "Settings",
        askPlaceholder = "Ask %s anything…",
        emptySubtitle = "Type or speak. I'll do the rest.",
        stopTask = "Stop task",
        thinking = "Thinking…",
        workingOnPhone = "Working on your phone…",
        done = "Done",
        stopped = "Stopped",
        couldntFinish = "Couldn't finish",
        showSteps = "Show steps",
        hideSteps = "Hide steps",
        tryIt = "Try it",
        later = "Later",
        greetingMorning = "Good morning",
        greetingAfternoon = "Hello",
        greetingEvening = "Good evening",
        greetingLate = "Up late?",
        tasksSubtitle = "your days with %s",
        safetyPaymentTitle = "Tap Pay yourself",
        safetyPaymentBody = "Saarthi never taps Pay or sees your PIN.",
        listening = "I'm listening…",
    )
    AppLanguage.HI -> SaarthiStrings(
        appTagline = "आपका फ़ोन साथी",
        agentSubtitle = "आपका फ़ोन एजेंट",
        statusOnline = "ऑनलाइन",
        statusWorking = "काम चल रहा है",
        statusSetupIncomplete = "सेटअप बाकी है",
        statusOffline = "इंटरनेट नहीं है",
        newChat = "नई चैट",
        navChat = "चैट",
        navTasks = "टास्क",
        navFiles = "फ़ाइलें",
        navAutoReply = "ऑटो-रिप्लाई",
        navSettings = "सेटिंग्स",
        askPlaceholder = "%s से कुछ भी पूछें…",
        emptySubtitle = "लिखें या बोलें। बाकी काम मैं कर दूँगा।",
        stopTask = "टास्क रोकें",
        thinking = "सोच रहा हूँ…",
        workingOnPhone = "आपके फ़ोन पर काम कर रहा हूँ…",
        done = "हो गया",
        stopped = "रोक दिया",
        couldntFinish = "पूरा नहीं हो सका",
        showSteps = "स्टेप्स देखें",
        hideSteps = "स्टेप्स छिपाएँ",
        tryIt = "आज़माएँ",
        later = "बाद में",
        greetingMorning = "सुप्रभात",
        greetingAfternoon = "नमस्ते",
        greetingEvening = "शुभ संध्या",
        greetingLate = "देर तक जाग रहे हैं?",
        tasksSubtitle = "%s के साथ आपका दिन",
        safetyPaymentTitle = "भुगतान खुद करें",
        safetyPaymentBody = "सारथी कभी भी Pay बटन नहीं दबाता या आपका PIN नहीं देखता।",
        listening = "मैं सुन रहा हूँ…",
    )
    AppLanguage.HINGLISH -> SaarthiStrings(
        appTagline = "Aapka phone saathi",
        agentSubtitle = "Aapka phone agent",
        statusOnline = "Online",
        statusWorking = "Kaam chal raha hai",
        statusSetupIncomplete = "Setup baki hai",
        statusOffline = "No internet",
        newChat = "New chat",
        navChat = "Chat",
        navTasks = "Tasks",
        navFiles = "Files",
        navAutoReply = "Auto-reply",
        navSettings = "Settings",
        askPlaceholder = "%s se kuch bhi poochhein…",
        emptySubtitle = "Likho ya bolo. Baaki main dekh lunga.",
        stopTask = "Task rokein",
        thinking = "Soch raha hoon…",
        workingOnPhone = "Phone par kaam kar raha hoon…",
        done = "Ho gaya",
        stopped = "Rok diya",
        couldntFinish = "Poora nahi ho paya",
        showSteps = "Steps dekhein",
        hideSteps = "Steps chhupayein",
        tryIt = "Try karo",
        later = "Baad mein",
        greetingMorning = "Good morning",
        greetingAfternoon = "Hello",
        greetingEvening = "Good evening",
        greetingLate = "Late night?",
        tasksSubtitle = "%s ke saath aapke din",
        safetyPaymentTitle = "Pay khud tap karein",
        safetyPaymentBody = "Saarthi kabhi Pay nahi dabata ya PIN nahi dekhta.",
        listening = "Sun raha hoon…",
    )
}

fun timeOfDayGreeting(strings: SaarthiStrings): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> strings.greetingMorning
        in 12..16 -> strings.greetingAfternoon
        in 17..21 -> strings.greetingEvening
        else -> strings.greetingLate
    }
}
