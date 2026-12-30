package com.example.services

import com.example.agent.SafetyGuard

data class ExtractedScreenDetails(
    val phoneNumbers: List<String> = emptyList(),
    val datesAndTimes: List<String> = emptyList(),
    val emails: List<String> = emptyList(),
    val addresses: List<String> = emptyList(),
)

data class ScreenReaderPayload(
    val appPackage: String,
    val rawText: String,
    val summary: String = "",
    val translated: String = "",
    val targetLanguage: String = "Hindi",
    val details: ExtractedScreenDetails = ExtractedScreenDetails(),
    val pausedForSafety: Boolean = false,
)

/**
 * Lightweight extractor and in-memory buffer for Smart Screen Reader ("Explain This Screen").
 * Never stores banking/payment content or passwords/OTPs.
 */
object ScreenReaderAnalyzer {
    private val PHONE_REGEX = Regex("""(?:\+?\d{1,3}[\s-]?)?(?:\(?\d{3,5}\)?[\s-]?)?\d{3,5}[\s-]?\d{4}""")
    private val EMAIL_REGEX = Regex("""[a-zA-Z0-9._%+\-]+@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,}""")
    private val DATE_REGEX = Regex(
        """\b(?:\d{1,2}[/\-]\d{1,2}(?:[/\-]\d{2,4})?|\d{1,2}\s+(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*(?:\s+\d{2,4})?|(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun)[a-z]*,?\s+\d{1,2}\s+[A-Za-z]+|\d{1,2}:\d{2}\s*(?:AM|PM|am|pm)?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val ADDRESS_HINT_REGEX = Regex(
        """\b\d{1,5}\s+[A-Za-z0-9.,\s]{3,40}\b(?:Street|St|Road|Rd|Avenue|Ave|Lane|Ln|Nagar|Marg|Sector|Block|Floor|Blvd|Drive|Dr|Colony|Plaza|Square)\b[^.\n]{0,30}""",
        RegexOption.IGNORE_CASE,
    )

    @Volatile
    var pendingCapture: ScreenReaderPayload? = null
        private set

    fun captureFromText(appPackage: String, rawText: String): ScreenReaderPayload {
        if (SafetyGuard.isBankingOrPaymentPackage(appPackage)) {
            return ScreenReaderPayload(
                appPackage = appPackage,
                rawText = "",
                summary = "Paused for safety: Saarthi never reads banking or payment apps.",
                pausedForSafety = true,
            ).also { pendingCapture = it }
        }
        val safeText = redactSensitive(rawText)
        val details = extractDetails(safeText)
        return ScreenReaderPayload(
            appPackage = appPackage,
            rawText = safeText.take(4_000),
            details = details,
            pausedForSafety = false,
        ).also { pendingCapture = it }
    }

    fun consumePending(): ScreenReaderPayload? {
        val item = pendingCapture
        pendingCapture = null
        return item
    }

    fun extractDetails(text: String): ExtractedScreenDetails {
        val clean = redactSensitive(text)
        val phones = PHONE_REGEX.findAll(clean)
            .map { it.value.trim() }
            .filter { digits -> digits.count(Char::isDigit) in 7..15 }
            .distinct()
            .take(6)
            .toList()
        val emails = EMAIL_REGEX.findAll(clean)
            .map { it.value.trim() }
            .distinct()
            .take(6)
            .toList()
        val dates = DATE_REGEX.findAll(clean)
            .map { it.value.trim() }
            .distinct()
            .take(8)
            .toList()
        val addresses = ADDRESS_HINT_REGEX.findAll(clean)
            .map { it.value.trim().replace(Regex("\\s+"), " ") }
            .distinct()
            .take(4)
            .toList()
        return ExtractedScreenDetails(
            phoneNumbers = phones,
            datesAndTimes = dates,
            emails = emails,
            addresses = addresses,
        )
    }

    fun redactSensitive(text: String): String {
        return text.lines().joinToString("\n") { line ->
            if (SafetyGuard.containsSensitiveCredential(line)) "[Hidden sensitive text]" else line
        }
    }
}
