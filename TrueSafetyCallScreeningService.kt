package com.truesafety.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.truesafety.app.data.SupabaseManager
import com.truesafety.app.security.MasterSecurityPro
import com.truesafety.app.ui.popup.AfterCallPopupActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TrueSafetyCallScreeningService : CallScreeningService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onScreenCall(callDetails: Call.Details) {
        val number = callDetails.handle?.schemeSpecificPart ?: ""
        val prefs = MasterSecurityPro.getEncryptedPrefs(this)
        val callerIdEnabled = prefs.getBoolean("caller_id_enabled", true)
        val autoProtection = prefs.getBoolean("auto_fraud_protection", true)
        val afterCallEnabled = prefs.getBoolean("after_call_popup_enabled", true)
        val localBlocked = MasterSecurityPro.loadEncryptedBlocklist(this).contains(number)

        val response = if (localBlocked) {
            CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSkipNotification(true)
                .build()
        } else {
            CallResponse.Builder().setDisallowCall(false).build()
        }
        respondToCall(callDetails, response)

        if (!localBlocked && callerIdEnabled && autoProtection && number.isNotBlank()) {
            scope.launch {
                val localContactName = lookupDeviceContactName(number)
                val lookup = SupabaseManager.lookupCallerStatus(number)
                val resolvedName = when {
                    localContactName.isNotBlank() -> localContactName
                    lookup.displayName.isNotBlank() -> lookup.displayName
                    lookup.classification == "VERIFIED_FRAUD" -> "Possible Fraud Risk"
                    lookup.classification == "SAFE" && number.contains("160") -> "Official Bank / Gov"
                    else -> "Unknown Caller"
                }
                if (afterCallEnabled) {
                    showAlert(number, lookup.classification, resolvedName, lookup.reportCount, lookup.confidenceScore)
                }
            }
        }
    }

    private fun lookupDeviceContactName(phone: String): String {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return ""
        }
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phone))
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.trim().orEmpty() else ""
            } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun showAlert(phone: String, status: String, callerName: String, reports: Int, confidence: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "true_safety_calls"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "True Safety Calls", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val title = when (status) {
            "VERIFIED_FRAUD" -> "ADVISORY: HIGH FRAUD REPORTS"
            "HIGH_RISK_PENDING_ADMIN", "SUSPICIOUS" -> "SUSPICIOUS CALLER"
            "SAFE", "CLEARED" -> callerName
            else -> callerName
        }
        val intent = Intent(this, AfterCallPopupActivity::class.java).apply {
            putExtra("phone", phone)
            putExtra("status", status)
            putExtra("caller_name", callerName)
            putExtra("report_count", reports)
            putExtra("confidence_score", confidence)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(
            this,
            101,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle(title)
            .setContentText("$phone • Reports: $reports")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(1001, notif)

        if (Settings.canDrawOverlays(this)) {
            Handler(Looper.getMainLooper()).post {
                try {
                    startActivity(intent)
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
