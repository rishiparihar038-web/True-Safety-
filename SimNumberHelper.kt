package com.truesafety.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

object SimNumberHelper {
    @SuppressLint("MissingPermission", "HardwareIds")
    fun detectSimPhoneNumber(context: Context): String {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_NUMBERS) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return ""

        return try {
            val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            val firstSub = subMgr?.activeSubscriptionInfoList?.firstOrNull()
            val subNumber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && firstSub != null) {
                subMgr.getPhoneNumber(firstSub.subscriptionId)
            } else {
                @Suppress("DEPRECATION")
                firstSub?.number
            }
            if (!subNumber.isNullOrBlank()) return subNumber

            val telMgr = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            @Suppress("DEPRECATION")
            telMgr?.line1Number ?: ""
        } catch (_: Exception) {
            ""
        }
    }
}
