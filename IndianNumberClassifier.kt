package com.truesafety.app.data

/**
 * On-device Indian Telecom / TRAI / RBI number & SMS header classifier.
 * Prevents false-positive blocking of genuine Government, Emergency, and Bank calls.
 */
object IndianNumberClassifier {

    private val OFFICIAL_HELPLINES = setOf(
        "1930", // National Cyber Crime Helpline
        "112",  // National Emergency Number
        "100", "101", "102", "108", "1091", "1098", "181", "1909"
    )

    fun normalizeDigits(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
            digits.length == 11 && digits.startsWith("0") -> digits.substring(1)
            else -> digits
        }
    }

    /**
     * Returns an official protection classification if matched, or null if standard lookup is needed.
     */
    fun classifyOfficialIndianNumber(rawNumber: String): CallerLookupResult? {
        val norm = normalizeDigits(rawNumber)
        if (norm in OFFICIAL_HELPLINES) {
            return CallerLookupResult(classification = "SAFE", reportCount = 0, confidenceScore = 100)
        }
        // RBI / TRAI 1600 (Banks, Financial Regulators, Govt) & 1601 (Regulated Services)
        if (norm.length == 10 && (norm.startsWith("1600") || norm.startsWith("1601"))) {
            return CallerLookupResult(classification = "SAFE", reportCount = 0, confidenceScore = 95)
        }
        return null
    }

    /**
     * Fallback classification when not found in Supabase fraud_numbers.
     */
    fun classifyPromotionalPrefix(rawNumber: String): CallerLookupResult? {
        val norm = normalizeDigits(rawNumber)
        if (norm.length == 10 && norm.startsWith("140")) {
            return CallerLookupResult(classification = "SUSPICIOUS", reportCount = 0, confidenceScore = 70)
        }
        return null
    }

    /**
     * Classifies Indian SMS Sender IDs using TRAI DLT suffixes (-G, -S, -T, -P)
     * and detects personal 10-digit numbers pretending to be Bank/KYC with links.
     */
    fun classifySmsSender(senderId: String, messageBody: String): String {
        val upper = senderId.trim().uppercase()
        return when {
            upper.endsWith("-G") -> "GOVERNMENT_SMS"
            upper.endsWith("-T") -> "TRANSACTIONAL_OTP"
            upper.endsWith("-S") -> "SERVICE_SMS"
            upper.endsWith("-P") -> "PROMOTIONAL_SMS"
            else -> {
                val digits = normalizeDigits(senderId)
                val bodyLower = messageBody.lowercase()
                val looksPhishing = (bodyLower.contains("kyc") || bodyLower.contains("blocked") || bodyLower.contains(".apk") || bodyLower.contains("http"))
                if (digits.length == 10 && looksPhishing) "SUSPICIOUS_SCAM_SMS" else "UNKNOWN"
            }
        }
    }

    fun getOriginTag(rawNumber: String): String {
        val trimmed = rawNumber.trim()
        val norm = normalizeDigits(trimmed)
        return when {
            norm in OFFICIAL_HELPLINES -> "India • Official Govt Helpline"
            norm.length == 10 && norm.startsWith("1600") -> "India • RBI/Govt Bank Series"
            norm.length == 10 && norm.startsWith("1601") -> "India • Verified Service Series"
            norm.length == 10 && norm.startsWith("140") -> "India • Telemarketing (140)"
            trimmed.startsWith("+") && !trimmed.startsWith("+91") -> "International Call • Be Cautious"
            norm.length == 10 -> "India • Mobile Network"
            else -> "Unknown Origin"
        }
    }
}
