package com.truesafety.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.activity.ComponentActivity
import com.truesafety.app.MainActivity
import com.truesafety.app.security.MasterSecurityPro

class PolicyActivity : ComponentActivity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val wv = WebView(this)
        wv.setBackgroundColor(Color.WHITE)
        wv.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        wv.addJavascriptInterface(object {
            @JavascriptInterface
            fun onPolicyAccepted() {
                MasterSecurityPro.getEncryptedPrefs(this@PolicyActivity)
                    .edit()
                    .putBoolean("policy_accepted", true)
                    .apply()
                val intent = Intent(this@PolicyActivity, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                startActivity(intent)
                finish()
            }
        }, "TrueSafetyBridge")
        wv.loadUrl("file:///android_asset/policy.html")
        setContentView(wv)
    }
}
