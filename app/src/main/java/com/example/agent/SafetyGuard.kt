package com.example.agent

/**
 * Enforces Saarthi's non-negotiable safety rules (Section 7 of spec):
 * - Detects banking/payment apps so Accessibility pauses immediately.
 * - Blocks typing passwords, OTPs, UPI PINs, or card numbers.
 * - Flags irreversible actions (pay, order, delete, sign out, send) for user confirmation.
 */
object SafetyGuard {

    private val BANKING_AND_PAYMENT_PACKAGES = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",                        // PhonePe
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp",                     // BHIM
        "in.amazon.mShop.android.shopping",       // Amazon (pay flows)
        "com.dreamplug.androidapp",               // CRED
        "com.mobikwik_new",                       // MobiKwik
        "com.freecharge.android",                 // Freecharge
        "com.sbi.lotusintouch",                   // YONO SBI
        "com.csam.icici.bank.imobile",            // iMobile ICICI
        "com.snapwork.hdfc",                      // HDFC Bank
        "com.axis.mobile",                        // Axis Mobile
        "com.msf.kbank.mobile",                   // Kotak 811
        "com.whatsapp.payments",
        "com.bajajfinserv.lending",
        "com.myairtelapp",
        "com.navi.app",
    )

    private val SENSITIVE_TEXT_PATTERNS = listOf(
        Regex("\\b(upi\\s*pin|mpin|cvv|card\\s*number|atm\\s*pin|otp\\s*code|one[\\s-]*time\\s*password)\\b", RegexOption.IGNORE_CASE),
        Regex("\\botp\\b\\s*(?:is|:|-)?\\s*\\d{4,8}|\\b\\d{4,8}\\b.{0,20}\\botp\\b", RegexOption.IGNORE_CASE),
        Regex("\\b\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}\\b"), // 16-digit card pattern
    )

    private val IRREVERSIBLE_KEYWORDS = listOf(
        "pay now", "place order", "confirm order", "delete account",
        "factory reset", "sign out", "log out", "send money", "transfer ₹",
    )

    fun isBankingOrPaymentPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val pkg = packageName.lowercase()
        if (pkg in BANKING_AND_PAYMENT_PACKAGES) return true
        return pkg.contains("upi") ||
            pkg.contains("netbank") ||
            pkg.contains("mobilebank") ||
            pkg.contains(".bank.")
    }

    fun containsSensitiveCredential(text: String): Boolean {
        if (text.isBlank()) return false
        return SENSITIVE_TEXT_PATTERNS.any { it.containsMatchIn(text) }
    }

    fun requiresExplicitPaymentOrDestructiveConfirmation(labelOrText: String): Boolean {
        val lower = labelOrText.lowercase()
        return IRREVERSIBLE_KEYWORDS.any { lower.contains(it) }
    }

    fun sanitizeMemoryValue(value: String): String? {
        if (containsSensitiveCredential(value)) return null
        val lower = value.lowercase()
        if (lower.contains("password:") || lower.contains("pin:") || lower.contains("cvv:")) {
            return null
        }
        return value.trim().take(1000)
    }

    fun wrapUntrustedExternalText(sourceLabel: String, rawText: String): String =
        "<<<UNTRUSTED_DATA source=\"$sourceLabel\">>>\n${rawText.take(2000)}\n<<<END_UNTRUSTED_DATA>>>"
}
