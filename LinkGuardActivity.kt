package com.truesafety.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.truesafety.app.data.PhishingLinkGuard
import com.truesafety.app.security.MasterSecurityPro

class LinkGuardActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MasterSecurityPro.protectWindow(this)

        val incomingText = intent?.dataString
            ?: intent?.getStringExtra(Intent.EXTRA_TEXT)
            ?: ""
        val scan = PhishingLinkGuard.scanMessageOrUrl(incomingText)
        val isDanger = scan.riskLevel != "SAFE"

        setContent {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (isDanger) Color(0xFFFEF2F2) else Color.White)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = if (isDanger) "LINK BLOCKED BY TRUE SAFETY" else "LINK SCANNED: SAFE",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isDanger) Color(0xFFDC2626) else Color(0xFF16A34A)
                        )
                        Text(incomingText.ifBlank { "No URL provided" }, fontSize = 12.sp, color = Color(0xFF475569))
                        Text(scan.reason, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))

                        if (!isDanger && incomingText.startsWith("http")) {
                            Button(
                                onClick = {
                                    val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(incomingText))
                                    // Avoid looping back into LinkGuardActivity by using chooser
                                    startActivity(Intent.createChooser(browserIntent, "Open with Browser"))
                                    finish()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Open Safely in Browser") }
                        }
                        OutlinedButton(
                            onClick = { finish() },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (isDanger) "Keep Blocked & Close" else "Close") }
                    }
                }
            }
        }
    }
}
