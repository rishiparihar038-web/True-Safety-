package com.truesafety.app.model

enum class RiskStatus { SAFE, SUSPICIOUS, VERIFIED_FRAUD, UNKNOWN }

data class CallerContact(
    val id: String,
    val name: String,
    val phoneNumber: String,
    val city: String,
    val verifiedProfession: String? = null,
    val status: RiskStatus,
    val verifiedReportCount: Int = 0,
    val suggestionCount: Int = 0,
    val lastCallTime: String = "",
    val isVerifiedSafe: Boolean = false
)

data class UserSettings(
    val callerIdEnabled: Boolean = true,
    val autoFraudProtection: Boolean = true,
    val afterCallPopupEnabled: Boolean = true,
    val smsProtectionEnabled: Boolean = true,
    val digitalArrestAlerts: Boolean = true,
    val seniorCitizenMode: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val familyProtectionEnabled: Boolean = true,
    val language: String = "en",
    val darkTheme: Boolean = false
)

data class FamilyMember(
    val id: String,
    val name: String,
    val phone: String,
    val consentGranted: Boolean
)

data class SecurityNotification(
    val id: String,
    val title: String,
    val message: String,
    val time: String,
    val isHighRisk: Boolean
)
