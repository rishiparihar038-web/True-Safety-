package com.truesafety.app.data

import android.content.Context
import android.content.pm.PackageManager

data class RemoteAppRisk(
    val detectedApps: List<String>,
    val hasRisk: Boolean
)

object FraudProtectionEngine {
    private val REMOTE_ACCESS_PACKAGES = mapOf(
        "com.anydesk.anydeskandroid" to "AnyDesk",
        "com.teamviewer.quicksupport.market" to "TeamViewer QuickSupport",
        "com.teamviewer.teamviewer.market.mobile" to "TeamViewer",
        "com.carriez.flutter_hbb" to "RustDesk",
        "com.sand.airdroid" to "AirDroid"
    )

    fun scanInstalledRemoteApps(context: Context): RemoteAppRisk {
        val pm = context.packageManager
        val found = mutableListOf<String>()
        REMOTE_ACCESS_PACKAGES.forEach { (pkg, label) ->
            try {
                pm.getPackageInfo(pkg, 0)
                found.add(label)
            } catch (_: PackageManager.NameNotFoundException) {
                // Not installed
            } catch (_: Exception) {
                // Restricted
            }
        }
        return RemoteAppRisk(detectedApps = found, hasRisk = found.isNotEmpty())
    }

    val SAFETY_CHECKLIST = listOf(
        "Never share OTP, UPI PIN, ATM PIN, or Banking password with any caller.",
        "Never install remote-access or screen-sharing apps (AnyDesk, TeamViewer) on a caller's request.",
        "Police, CBI, RBI, and Courts NEVER conduct 'Digital Arrest' over WhatsApp or video calls.",
        "Verify bank/government calls via official 1600xx series or call 1930 to report cyber fraud."
    )
}
