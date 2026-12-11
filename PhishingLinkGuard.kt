package com.truesafety.app.data

data class LinkScanResult(
    val riskLevel: String, // SAFE, SUSPICIOUS, DANGER_APK
    val reason: String
)

object PhishingLinkGuard {
    private val SCAM_KEYWORDS = listOf(
        "kyc", "suspended", "blocked", "pan update", "electricity",
        "challan", "lottery", "cashback", "reward", "verify now", "apk"
    )
    private val SHORTENERS = listOf("bit.ly/", "tinyurl.com/", "cutt.ly/", "rb.gy/", "t.co/")
    private val OFFICIAL_GOV_TLDS = listOf(".gov.in", ".nic.in", ".bank.in", "sancharsaathi.gov.in", "cybercrime.gov.in")

    fun scanMessageOrUrl(input: String): LinkScanResult {
        val text = input.trim()
        val lower = text.lowercase()
        if (text.isBlank()) return LinkScanResult("SAFE", "Enter an SMS or link to check.")

        // 1. Direct APK / executable download trap
        if (lower.contains(".apk") || lower.contains(".exe")) {
            return LinkScanResult(
                "DANGER_APK",
                "HIGH DANGER: Contains .apk/.exe file link! Never install apps from WhatsApp/SMS."
            )
        }

        // 2. Check if URL present
        val hasUrl = Regex("https?://[^\s]+", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            lower.contains("www.")
        val isOfficialGov = OFFICIAL_GOV_TLDS.any { lower.contains(it) }

        if (hasUrl && !isOfficialGov) {
            if (SHORTENERS.any { lower.contains(it) }) {
                return LinkScanResult(
                    "SUSPICIOUS",
                    "WARNING: Hidden shortened URL detected. Do not enter OTP or UPI PIN."
                )
            }
            if (SCAM_KEYWORDS.any { lower.contains(it) }) {
                return LinkScanResult(
                    "DANGER_APK",
                    "PHISHING ALERT: Unofficial link with KYC/Challan/Bank urgency."
                )
            }
            if (lower.startsWith("http://")) {
                return LinkScanResult(
                    "SUSPICIOUS",
                    "UNSAFE HTTP LINK: Not encrypted (HTTPS missing)."
                )
            }
        }

        if (SCAM_KEYWORDS.any { lower.contains(it) } && (lower.contains("click") || lower.contains("link"))) {
            return LinkScanResult("SUSPICIOUS", "SUSPICIOUS: Typical scam wording detected.")
        }

        return LinkScanResult("SAFE", "No .apk or known phishing pattern detected.")
    }
}
