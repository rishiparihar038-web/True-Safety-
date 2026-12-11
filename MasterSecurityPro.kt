package com.truesafety.app.security

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.view.WindowManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.truesafety.app.config.AppConfig
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator

data class SecurityAuditResult(
    val isRooted: Boolean,
    val isDebuggerAttached: Boolean,
    val isHookingDetected: Boolean,
    val isEmulator: Boolean,
    val isSignatureValid: Boolean
) {
    val hasRisk: Boolean
        get() = isRooted || isDebuggerAttached || isHookingDetected || !isSignatureValid
}

object MasterSecurityPro {

    private const val KEY_ALIAS = "TrueSafetyHardwareKey"

    fun protectWindow(activity: Activity) {
        activity.window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
    }

    fun getEncryptedPrefs(context: Context) = EncryptedSharedPreferences.create(
        context,
        "true_safety_secure_prefs",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun ensureKeystoreKey() {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(KEY_ALIAS)) {
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            kg.init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            kg.generateKey()
        }
    }

    fun runAudit(context: Context): SecurityAuditResult {
        return SecurityAuditResult(
            isRooted = checkRoot(),
            isDebuggerAttached = checkDebugger(context),
            isHookingDetected = checkHooking(),
            isEmulator = checkEmulator(),
            isSignatureValid = verifyApkSignature(context)
        )
    }

    private fun checkRoot(): Boolean {
        if (Build.TAGS?.contains("test-keys") == true) return true
        val paths = listOf("/system/app/Superuser.apk", "/sbin/su", "/system/bin/su", "/system/xbin/su", "/data/local/xbin/su", "/sbin/magisk")
        return paths.any { File(it).exists() }
    }

    private fun checkDebugger(context: Context): Boolean {
        val flag = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return flag || Debug.isDebuggerConnected()
    }

    private fun checkHooking(): Boolean {
        val paths = listOf("/data/local/tmp/frida-server", "/system/framework/XposedBridge.jar", "/system/lib/libxposed_art.so")
        return paths.any { File(it).exists() }
    }

    private fun checkEmulator(): Boolean {
        return Build.FINGERPRINT.startsWith("generic") ||
            Build.MODEL.contains("Emulator") ||
            Build.HARDWARE.contains("goldfish")
    }

    @Suppress("DEPRECATION")
    private fun verifyApkSignature(context: Context): Boolean {
        val expected = AppConfig.EXPECTED_RELEASE_SHA256
        if (expected.startsWith("REPLACE_")) return (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return try {
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
            } else {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
            } ?: return false
            sigs.any { s ->
                val hex = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02X".format(it) }
                hex.equals(expected, ignoreCase = true)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun saveEncryptedBlocklist(context: Context, numbers: Set<String>) {
        getEncryptedPrefs(context).edit().putStringSet("local_blocklist", numbers).apply()
    }

    fun loadEncryptedBlocklist(context: Context): Set<String> {
        return getEncryptedPrefs(context).getStringSet("local_blocklist", emptySet()) ?: emptySet()
    }

}
